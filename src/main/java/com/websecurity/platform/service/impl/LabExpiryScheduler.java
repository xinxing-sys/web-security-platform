package com.websecurity.platform.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.websecurity.platform.config.DockerLabProperties;
import com.websecurity.platform.entity.LabSession;
import com.websecurity.platform.mapper.LabSessionMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.util.List;

@Component
public class LabExpiryScheduler {

    private static final String STATUS_RUNNING = "RUNNING";
    private static final String STATUS_STOPPING = "STOPPING";
    private static final String STATUS_EXPIRED = "EXPIRED";

    private final LabSessionMapper labSessionMapper;
    private final DockerComposeManager dockerComposeManager;
    private final DockerLabProperties dockerLabProperties;
    /**
     * 自动过期回收开关。
     * 默认关闭，避免平台启动后自动销毁靶场实例。
     */
    @Value("${app.docker.expiry-auto-reclaim-enabled:false}")
    private boolean expiryAutoReclaimEnabled;



    public LabExpiryScheduler(
            LabSessionMapper labSessionMapper,
            DockerComposeManager dockerComposeManager,
            DockerLabProperties dockerLabProperties) {
        this.labSessionMapper = labSessionMapper;
        this.dockerComposeManager = dockerComposeManager;
        this.dockerLabProperties = dockerLabProperties;
    }

    /**
     * 定期扫描已经到期的靶场实例。
     */
    @Scheduled(
            fixedDelayString =
                    "${app.docker.expiry-scan-interval-ms:60000}"
    )
    public synchronized void scanExpiredInstances() {

        // 自动回收开关关闭时，不查询、不销毁任何靶场实例。
        if (!expiryAutoReclaimEnabled) {
            return;
        }

        LocalDateTime now = LocalDateTime.now();

        List<LabSession> expiredSessions =
                labSessionMapper.selectList(
                        new LambdaQueryWrapper<LabSession>()
                                .eq(
                                        LabSession::getStatus,
                                        STATUS_RUNNING
                                )
                                .isNotNull(
                                        LabSession::getExpiresAt
                                )
                                .le(
                                        LabSession::getExpiresAt,
                                        now
                                )
                );

        if (expiredSessions == null || expiredSessions.isEmpty()) {
            return;
        }

        for (LabSession item : expiredSessions) {
            try {
                reclaimExpiredInstance(item.getId());
            } catch (Exception e) {
                recordReclaimFailure(item.getId(), e);
            }
        }
    }

    /**
     * 回收指定的到期实例。
     */
    private void reclaimExpiredInstance(Long sessionId) {

        if (sessionId == null) {
            throw new IllegalArgumentException(
                    "靶场实例记录ID不能为空"
            );
        }

        LabSession session = labSessionMapper.selectById(sessionId);

        if (session == null
                || !STATUS_RUNNING.equals(session.getStatus())) {
            return;
        }

        if (session.getExpiresAt() == null
                || session.getExpiresAt().isAfter(LocalDateTime.now())) {
            return;
        }

        // 检查实例必要信息。
        if (session.getTaskId() == null
                || session.getHostPort() == null
                || session.getInstanceKey() == null) {
            throw new IllegalStateException(
                    "靶场实例记录不完整，拒绝自动回收"
            );
        }

        String expectedProjectName =
                "lab_task_" + session.getTaskId();

        if (!expectedProjectName.equals(session.getInstanceKey())) {
            throw new IllegalStateException(
                    "实例名称与任务ID不匹配，拒绝自动回收"
            );
        }

        // 检查端口范围。
        Integer portStart = dockerLabProperties.getPortStart();
        Integer portEnd = dockerLabProperties.getPortEnd();

        int hostPort = session.getHostPort();

        if (portStart == null
                || portEnd == null
                || hostPort < portStart
                || hostPort > portEnd) {
            throw new IllegalStateException(
                    "实例端口不在允许范围内，拒绝自动回收"
            );
        }

        // 检查实例目录，防止路径越界。
        Path instancesRoot = Paths.get(
                dockerLabProperties.getInstancesDir()
        ).toAbsolutePath().normalize();

        Path instanceDir = instancesRoot
                .resolve(expectedProjectName)
                .normalize();

        if (!instanceDir.startsWith(instancesRoot)
                || instanceDir.equals(instancesRoot)) {
            throw new IllegalStateException(
                    "实例目录校验失败，拒绝自动回收"
            );
        }

        Path envFile = instanceDir.resolve(".env");

        /*
         * 原子锁定实例。
         *
         * 只有数据库状态仍为 RUNNING，
         * 并且实例确实已经到期，才允许执行销毁。
         */
        int lockedRows = labSessionMapper.update(
                null,
                new LambdaUpdateWrapper<LabSession>()
                        .eq(LabSession::getId, sessionId)
                        .eq(
                                LabSession::getStatus,
                                STATUS_RUNNING
                        )
                        .le(
                                LabSession::getExpiresAt,
                                LocalDateTime.now()
                        )
                        .set(
                                LabSession::getStatus,
                                STATUS_STOPPING
                        )
        );

        if (lockedRows != 1) {
            return;
        }

        /*
         * 注意：
         * 从这里开始，实例已经被当前任务锁定。
         *
         * Docker销毁过程中如果出现异常，
         * 不能直接恢复为RUNNING。
         * 因为Docker命令可能已经产生部分资源变更。
         */

        dockerComposeManager.destroyExpiredInstance(
                expectedProjectName,
                envFile,
                hostPort
        );

        /*
         * Docker销毁成功后，更新数据库。
         */
        int updatedRows = labSessionMapper.update(
                null,
                new LambdaUpdateWrapper<LabSession>()
                        .eq(LabSession::getId, sessionId)
                        .eq(
                                LabSession::getStatus,
                                STATUS_STOPPING
                        )
                        .set(
                                LabSession::getStatus,
                                STATUS_EXPIRED
                        )
                        .set(LabSession::getHostPort, null)
                        .set(LabSession::getWebContainerId, null)
                        .set(LabSession::getDbContainerId, null)
                        .set(LabSession::getAccessUrl, null)
                        .set(
                                LabSession::getStoppedAt,
                                LocalDateTime.now()
                        )
                        .set(LabSession::getLastError, null)
        );

        if (updatedRows != 1) {
            throw new IllegalStateException(
                    "Docker资源已销毁，但数据库状态同步失败，"
                            + "实例保持STOPPING，等待人工核查。实例ID："
                            + sessionId
            );
        }

        System.out.println(
                "靶场实例自动过期销毁成功："
                        + expectedProjectName
                        + "，原端口："
                        + hostPort
        );
    }

    /**
     * 记录自动销毁异常。
     *
     * 重要：
     * 不再将STOPPING恢复成RUNNING。
     *
     * 因为Docker销毁命令可能已经产生部分影响，
     * 无法仅凭Java异常判断容器和数据卷是否完整。
     *
     * 保留STOPPING，等待管理员人工核查。
     */
    /**
     * 记录自动回收异常。
     *
     * RUNNING：预检查失败，尚未执行Docker销毁，保留RUNNING。
     * STOPPING：Docker操作结果不确定，保留STOPPING并等待人工核查。
     *
     * 此方法只更新错误信息，不修改实例状态。
     */
    private void recordReclaimFailure(
            Long sessionId,
            Exception exception) {

        if (sessionId == null) {
            return;
        }

        try {
            LabSession current = labSessionMapper.selectById(sessionId);

            if (current == null) {
                System.err.println(
                        "记录自动回收异常失败，实例记录不存在，ID：" + sessionId
                );
                return;
            }

            String currentStatus = current.getStatus();

            if (!STATUS_RUNNING.equals(currentStatus)
                    && !STATUS_STOPPING.equals(currentStatus)) {
                System.err.println(
                        "自动回收异常发生时实例状态已变化，不覆盖错误信息。ID："
                                + sessionId
                                + "，当前状态："
                                + currentStatus
                );
                return;
            }

            String message = exception.getMessage();

            if (message == null || message.isBlank()) {
                message = exception.getClass().getSimpleName();
            }

            String errorPrefix = STATUS_STOPPING.equals(currentStatus)
                    ? "自动回收结果不确定，需要人工核查："
                    : "自动回收预检查失败（未执行Docker销毁）：";

            int updatedRows = labSessionMapper.update(
                    null,
                    new LambdaUpdateWrapper<LabSession>()
                            .eq(LabSession::getId, sessionId)
                            .eq(LabSession::getStatus, currentStatus)
                            .set(
                                    LabSession::getLastError,
                                    errorPrefix + message
                            )
            );

            System.err.println(
                    "靶场实例自动回收异常，记录ID："
                            + sessionId
                            + "，当前状态："
                            + currentStatus
                            + "，错误信息更新行数："
                            + updatedRows
                            + "，原因："
                            + message
            );

        } catch (Exception recordException) {
            System.err.println(
                    "记录自动回收异常时发生错误，记录ID："
                            + sessionId
                            + "，原因："
                            + recordException.getMessage()
            );
        }
    }
}
