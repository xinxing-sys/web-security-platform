
package com.websecurity.platform.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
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
    private static final String STATUS_STOPPING = "STOPPING";
    private static final String STATUS_EXPIRED = "EXPIRED";
    private static final String STATUS_FAILED = "FAILED";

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
     * 每隔指定时间扫描已经到期的靶场实例。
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

        for (LabSession item : expiredSessions) {
            try {
                reclaimExpiredInstance(item.getId());
            } catch (Exception e) {
                recordReclaimFailure(item.getId(), e);
            }
        }
    }

    /**
     * 回收指定到期实例。
     */
    private void reclaimExpiredInstance(Long sessionId) {

        if (sessionId == null) {
            throw new IllegalArgumentException("靶场实例记录ID不能为空");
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

        if (session.getTaskId() == null
                || session.getHostPort() == null
                || session.getInstanceKey() == null) {
            throw new IllegalStateException("靶场实例记录不完整，拒绝自动回收");
        }

        String expectedProjectName = "lab_task_" + session.getTaskId();

        if (!expectedProjectName.equals(session.getInstanceKey())) {
            throw new IllegalStateException("实例名称与任务ID不匹配，拒绝自动回收");
        }

        Integer portStart = dockerLabProperties.getPortStart();
        Integer portEnd = dockerLabProperties.getPortEnd();

        int hostPort = session.getHostPort();

        if (portStart == null
                || portEnd == null
                || hostPort < portStart
                || hostPort > portEnd) {
            throw new IllegalStateException("实例端口不在允许范围内，拒绝自动回收");
        }

        Path instancesRoot = Paths.get(
                dockerLabProperties.getInstancesDir()
        ).toAbsolutePath().normalize();

        Path instanceDir = instancesRoot
                .resolve(expectedProjectName)
                .normalize();

        if (!instanceDir.startsWith(instancesRoot)
                || instanceDir.equals(instancesRoot)) {
            throw new IllegalStateException("实例目录校验失败，拒绝自动回收");
        }

        Path envFile = instanceDir.resolve(".env");

        // 原子占用实例，避免管理员操作与自动回收同时执行。
        int lockedRows = labSessionMapper.update(
                null,
                new LambdaUpdateWrapper<LabSession>()
                        .eq(LabSession::getId, sessionId)
                        .eq(LabSession::getStatus, STATUS_RUNNING)
                        .le(LabSession::getExpiresAt, LocalDateTime.now())
                        .set(LabSession::getStatus, STATUS_STOPPING)
        );

        if (lockedRows != 1) {
            return;
        }

        // 取得操作权后，才执行自动过期销毁。
        dockerComposeManager.destroyExpiredInstance(
                expectedProjectName,
                envFile,
                hostPort
        );

        // Docker销毁成功后，更新数据库记录。
        int updatedRows = labSessionMapper.update(
                null,
                new LambdaUpdateWrapper<LabSession>()
                        .eq(LabSession::getId, sessionId)
                        .eq(LabSession::getStatus, STATUS_STOPPING)
                        .set(LabSession::getStatus, STATUS_EXPIRED)
                        .set(LabSession::getHostPort, null)
                        .set(LabSession::getWebContainerId, null)
                        .set(LabSession::getDbContainerId, null)
                        .set(LabSession::getAccessUrl, null)
                        .set(LabSession::getStoppedAt, LocalDateTime.now())
                        .set(LabSession::getLastError, null)
        );

        if (updatedRows != 1) {
            throw new IllegalStateException(
                    "Docker实例已销毁，但数据库状态更新失败，实例ID："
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
     * 记录自动回收失败。
     * 只有仍处于 STOPPING 的记录才恢复为 RUNNING 并记录错误。
     * 下次扫描仍可重新尝试回收。
     */
    private void recordReclaimFailure(
            Long sessionId,
            Exception exception) {

        if (sessionId == null) {
            return;
        }

        try {
            String message = exception.getMessage();

            if (message == null || message.isBlank()) {
                message = exception.getClass().getSimpleName();
            }

            labSessionMapper.update(
                    null,
                    new LambdaUpdateWrapper<LabSession>()
                            .eq(LabSession::getId, sessionId)
                            .eq(LabSession::getStatus, STATUS_STOPPING)
                            .set(LabSession::getStatus, STATUS_RUNNING)
                            .set(
                                    LabSession::getLastError,
                                    "自动回收失败：" + message
                            )
            );

            System.err.println(
                    "靶场实例自动回收失败，记录ID："
                            + sessionId
                            + "，原因："
                            + message
            );

        } catch (Exception recordException) {
            System.err.println(
                    "记录自动回收失败信息时发生异常，记录ID："
                            + sessionId
                            + "，原因："
                            + recordException.getMessage()
            );
        }
    }
}
