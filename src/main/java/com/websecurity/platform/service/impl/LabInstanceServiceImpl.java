package com.websecurity.platform.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.websecurity.platform.config.DockerLabProperties;
import com.websecurity.platform.entity.LabSession;
import com.websecurity.platform.mapper.LabSessionMapper;
import com.websecurity.platform.service.LabInstanceService;
import com.websecurity.platform.service.LabSessionService;
import org.springframework.stereotype.Service;

import java.nio.file.Path;
import java.time.LocalDateTime;

@Service
public class LabInstanceServiceImpl implements LabInstanceService {

    private static final String STATUS_STARTING = "STARTING";
    private static final String STATUS_RUNNING = "RUNNING";
    private static final String STATUS_FAILED = "FAILED";

    private final LabSessionMapper labSessionMapper;
    private final LabSessionService labSessionService;
    private final DockerComposeManager dockerComposeManager;
    private final LabPortAllocator labPortAllocator;
    private final DockerLabProperties dockerLabProperties;

    public LabInstanceServiceImpl(
            LabSessionMapper labSessionMapper,
            LabSessionService labSessionService,
            DockerComposeManager dockerComposeManager,
            LabPortAllocator labPortAllocator,
            DockerLabProperties dockerLabProperties) {

        this.labSessionMapper = labSessionMapper;
        this.labSessionService = labSessionService;
        this.dockerComposeManager = dockerComposeManager;
        this.labPortAllocator = labPortAllocator;
        this.dockerLabProperties = dockerLabProperties;
    }

    /**
     * 启动或复用靶场实例。
     *
     * 一个实验任务只对应一个DVWA实例。
     */
    @Override
    public synchronized LabSession startOrReuse(
            Long userId,
            Long taskId) {

        labSessionService.validateTaskForLab(userId, taskId);

        String projectName = "lab_task_" + taskId;

        LabSession session = labSessionMapper.selectOne(
                new LambdaQueryWrapper<LabSession>()
                        .eq(LabSession::getTaskId, taskId)
                        .eq(LabSession::getUserId, userId)
                        .last("LIMIT 1")
        );

        // 已有实例仍在有效期内且容器正常运行，直接复用。
        if (session != null
                && STATUS_RUNNING.equals(session.getStatus())
                && session.getExpiresAt() != null
                && session.getExpiresAt().isAfter(LocalDateTime.now())) {

            boolean webRunning =
                    dockerComposeManager.isContainerRunning(
                            session.getWebContainerId()
                    );

            boolean dbRunning =
                    dockerComposeManager.isContainerRunning(
                            session.getDbContainerId()
                    );

            if (webRunning && dbRunning) {
                return session;
            }
        }

        // 分配或复用端口。
        int port;

        if (session != null
                && session.getHostPort() != null
                && labPortAllocator.canReusePort(
                session.getHostPort(),
                taskId
        )) {

            port = session.getHostPort();

        } else {

            port = labPortAllocator.allocate(taskId);
        }

        // 创建或更新实例记录。
        if (session == null) {

            session = new LabSession();

            session.setUserId(userId);
            session.setTaskId(taskId);
            session.setLabType("DVWA");
            session.setInstanceKey(projectName);
            session.setHostPort(port);
            session.setStatus(STATUS_STARTING);

            labSessionMapper.insert(session);

        } else {

            session.setInstanceKey(projectName);
            session.setHostPort(port);
            session.setStatus(STATUS_STARTING);
            session.setLastError(null);

            labSessionMapper.updateById(session);
        }

        Path envFile = null;

        try {

            // 创建独立实例配置。
            envFile = dockerComposeManager.prepareInstance(
                    projectName,
                    port
            );

            // 启动Docker Compose项目。
            dockerComposeManager.start(
                    projectName,
                    envFile
            );

            // 获取容器ID。
            String webContainerId =
                    dockerComposeManager.getContainerId(
                            projectName,
                            envFile,
                            "dvwa"
                    );

            String dbContainerId =
                    dockerComposeManager.getContainerId(
                            projectName,
                            envFile,
                            "db"
                    );

            if (webContainerId == null
                    || dbContainerId == null) {

                throw new IllegalStateException(
                        "Docker容器创建失败，未能获取完整容器ID"
                );
            }

            // 等待Web容器启动。
            dockerComposeManager.waitForWebContainer(
                    webContainerId
            );

            // 检查数据库容器。
            if (!dockerComposeManager.isContainerRunning(
                    dbContainerId
            )) {

                throw new IllegalStateException(
                        "DVWA数据库容器未正常运行"
                );
            }

            // 等待DVWA网页响应。
            dockerComposeManager.waitForHttp(
                    "http://127.0.0.1:" + port + "/setup.php"
            );

            // 更新运行状态和有效期。
            LocalDateTime now = LocalDateTime.now();

            Integer lifetime =
                    dockerLabProperties.getInitialLifetimeMinutes();

            if (lifetime == null || lifetime <= 0) {
                throw new IllegalStateException(
                        "靶场初始有效时间配置不正确"
                );
            }

            session.setWebContainerId(webContainerId);
            session.setDbContainerId(dbContainerId);
            session.setHostPort(port);
            session.setAccessUrl(
                    "http://localhost:" + port
            );
            session.setStatus(STATUS_RUNNING);
            session.setStartedAt(now);
            session.setExpiresAt(now.plusMinutes(lifetime));
            session.setStoppedAt(null);
            session.setLastError(null);

            labSessionMapper.updateById(session);

            return session;

        } catch (Exception e) {

            String errorMessage = e.getMessage();

            // 启动失败时尝试停止本次实例。
            if (envFile != null) {
                try {
                    dockerComposeManager.stop(
                            projectName,
                            envFile
                    );
                } catch (Exception cleanupException) {
                    errorMessage = errorMessage
                            + "；容器清理失败："
                            + cleanupException.getMessage();
                }
            }

            session.setStatus(STATUS_FAILED);
            session.setLastError(errorMessage);

            labSessionMapper.updateById(session);

            throw new IllegalStateException(
                    "DVWA靶场实例启动失败：" + errorMessage,
                    e
            );
        }
    }
}