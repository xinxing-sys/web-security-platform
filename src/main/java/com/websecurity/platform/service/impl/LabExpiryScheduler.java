package com.websecurity.platform.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.websecurity.platform.config.DockerLabProperties;
import com.websecurity.platform.entity.LabSession;
import com.websecurity.platform.mapper.LabSessionMapper;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.util.List;

@Component
public class LabExpiryScheduler {

    private static final String STATUS_RUNNING = "RUNNING";
    private static final String STATUS_EXPIRED = "EXPIRED";

    private final LabSessionMapper labSessionMapper;
    private final DockerComposeManager dockerComposeManager;
    private final DockerLabProperties dockerLabProperties;

    public LabExpiryScheduler(
            LabSessionMapper labSessionMapper,
            DockerComposeManager dockerComposeManager,
            DockerLabProperties dockerLabProperties) {

        this.labSessionMapper = labSessionMapper;
        this.dockerComposeManager = dockerComposeManager;
        this.dockerLabProperties = dockerLabProperties;
    }

    /**
     * 定时扫描已经到期的靶场实例。
     *
     * 默认每60秒执行一次。
     */
    @Scheduled(
            fixedDelayString =
                    "${app.docker.expiry-scan-interval-ms:60000}"
    )
    public synchronized void scanExpiredInstances() {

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

        for (LabSession scannedSession : expiredSessions) {

            try {

                reclaimExpiredInstance(scannedSession.getId());

            } catch (Exception e) {

                recordReclaimFailure(
                        scannedSession.getId(),
                        e
                );
            }
        }
    }

    /**
     * 回收指定数据库记录对应的到期实例。
     *
     * 每次回收前重新查询数据库，避免使用过期的扫描结果。
     */
    private void reclaimExpiredInstance(Long sessionId) {

        if (sessionId == null) {
            throw new IllegalArgumentException(
                    "靶场实例记录ID不能为空"
            );
        }

        // 1. 重新读取数据库中的最新记录。
        LabSession session =
                labSessionMapper.selectById(sessionId);

        if (session == null) {
            return;
        }

        // 2. 只处理运行中的实例。
        if (!STATUS_RUNNING.equals(session.getStatus())) {
            return;
        }

        // 3. 没有有效期的旧实例不参与自动回收。
        if (session.getExpiresAt() == null) {
            return;
        }

        // 4. 再次检查是否已经到期。
        LocalDateTime now = LocalDateTime.now();

        if (session.getExpiresAt().isAfter(now)) {
            return;
        }

        // 5. 检查必要字段。
        if (session.getTaskId() == null
                || session.getHostPort() == null
                || session.getInstanceKey() == null) {

            throw new IllegalStateException(
                    "靶场实例记录不完整，拒绝自动回收"
            );
        }

        // 6. 根据任务ID生成预期项目名称。
        String expectedProjectName =
                "lab_task_" + session.getTaskId();

        // 7. 确保数据库中的实例名称与任务ID一致。
        if (!expectedProjectName.equals(
                session.getInstanceKey())) {

            throw new IllegalStateException(
                    "实例名称与任务ID不匹配，拒绝自动回收"
            );
        }

        // 8. 检查端口范围。
        Integer portStart =
                dockerLabProperties.getPortStart();

        Integer portEnd =
                dockerLabProperties.getPortEnd();

        int hostPort = session.getHostPort();

        if (portStart == null
                || portEnd == null
                || hostPort < portStart
                || hostPort > portEnd) {

            throw new IllegalStateException(
                    "实例端口不在允许范围内，拒绝自动回收"
            );
        }

        // 9. 根据受控实例目录生成.env路径。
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

        // 10. 执行严格校验后的Docker销毁。
        // DockerComposeManager内部还会校验.env中的端口。
        dockerComposeManager.destroyExpiredInstance(
                expectedProjectName,
                envFile,
                hostPort
        );

        // 11. Docker销毁成功后，才更新数据库。
        session.setStatus(STATUS_EXPIRED);

        // 释放数据库中的端口唯一值。
        session.setHostPort(null);

        // 清除已经销毁的容器信息。
        session.setWebContainerId(null);
        session.setDbContainerId(null);
        session.setAccessUrl(null);

        session.setStoppedAt(LocalDateTime.now());
        session.setLastError(null);

        int updatedRows = labSessionMapper.updateById(session);

        if (updatedRows != 1) {
            throw new IllegalStateException(
                    "Docker实例已销毁，但数据库状态更新失败，"
                            + "需要检查实例记录ID：" + sessionId
            );
        }

        System.out.println(
                "靶场实例自动回收成功："
                        + expectedProjectName
                        + "，原端口："
                        + hostPort
        );
    }

    /**
     * 记录自动回收失败原因。
     *
     * 失败时不释放端口，不修改实例状态。
     */
    private void recordReclaimFailure(
            Long sessionId,
            Exception exception) {

        if (sessionId == null) {
            return;
        }

        try {

            // 重新读取记录，避免用旧对象覆盖数据库中的新状态。
            LabSession latestSession =
                    labSessionMapper.selectById(sessionId);

            if (latestSession == null) {
                return;
            }

            // 只有仍处于运行状态的记录才更新错误信息。
            if (!STATUS_RUNNING.equals(
                    latestSession.getStatus())) {
                return;
            }

            String message = exception.getMessage();

            if (message == null || message.isBlank()) {
                message = exception.getClass().getSimpleName();
            }

            latestSession.setLastError(
                    "自动回收失败：" + message
            );

            labSessionMapper.updateById(latestSession);

            System.err.println(
                    "靶场实例自动回收失败，记录ID："
                            + sessionId
                            + "，原因："
                            + message
            );

        } catch (Exception recordException) {

            System.err.println(
                    "记录靶场自动回收失败信息时发生异常，记录ID："
                            + sessionId
                            + "，原因："
                            + recordException.getMessage()
            );
        }
    }
}