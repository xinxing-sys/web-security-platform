
package com.websecurity.platform.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.websecurity.platform.config.DockerLabProperties;
import com.websecurity.platform.entity.LabSession;
import com.websecurity.platform.mapper.LabSessionMapper;
import com.websecurity.platform.service.LabInstanceService;
import com.websecurity.platform.service.LabSessionService;
import org.springframework.stereotype.Service;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;

@Service
public class LabInstanceServiceImpl implements LabInstanceService {

    private static final String STATUS_STARTING = "STARTING";
    private static final String STATUS_RUNNING = "RUNNING";
    private static final String STATUS_FAILED = "FAILED";
    private static final String STATUS_STOPPED = "STOPPED";
    private static final String STATUS_EXPIRED = "EXPIRED";

    private final LabSessionMapper labSessionMapper;
    private final LabSessionService labSessionService;
    private final DockerComposeManager dockerComposeManager;
    private final LabPortAllocator labPortAllocator;
    private final DockerLabProperties dockerLabProperties;
    private final DvwaInitializer dvwaInitializer;
    private final DvwaSessionManager dvwaSessionManager;

    public LabInstanceServiceImpl(
            LabSessionMapper labSessionMapper,
            LabSessionService labSessionService,
            DockerComposeManager dockerComposeManager,
            LabPortAllocator labPortAllocator,
            DockerLabProperties dockerLabProperties,
            DvwaInitializer dvwaInitializer,
            DvwaSessionManager dvwaSessionManager) {

        this.labSessionMapper = labSessionMapper;
        this.labSessionService = labSessionService;
        this.dockerComposeManager = dockerComposeManager;
        this.labPortAllocator = labPortAllocator;
        this.dockerLabProperties = dockerLabProperties;
        this.dvwaInitializer = dvwaInitializer;
        this.dvwaSessionManager = dvwaSessionManager;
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

                // Java应用重启后，内存会话可能已经丢失。
                // 只有会话不存在时才重新登录，不重新初始化数据库。
                if (dvwaSessionManager.getSession(taskId) == null) {

                    dvwaSessionManager.authenticate(
                            taskId,
                            session.getHostPort()
                    );
                }

                return session;
            }
        }

        // 分配或复用端口。
        int port;

        if (session != null
                && session.getHostPort() != null
                && labPortAllocator.canReusePort(
                session.getHostPort(),
                session.getId()
        )) {

            port = session.getHostPort();

        } else {

            port = labPortAllocator.allocate(
                    taskId,
                    session == null ? null : session.getId()
            );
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

            // 检查并自动初始化DVWA数据库。
            // 已初始化的实例不会再次重置数据库。
            dvwaInitializer.initialize(port);

            // 数据库初始化检查通过后，执行DVWA自动登录。
            dvwaSessionManager.authenticate(
                    taskId,
                    port
            );

            // 自动登录验证通过后，才允许标记实例为RUNNING。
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

            // 登录或启动失败时清除当前任务的内存会话。
            dvwaSessionManager.removeSession(taskId);

            String errorMessage = e.getMessage();

            // 启动失败时尝试停止本次实例。
            // 这里只停止容器，不删除数据卷。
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

    /**
     * 手动销毁当前学生指定任务的DVWA实例。
     *
     * 只允许销毁当前用户自己的实例。
     * 成功后删除容器、网络和实例专属数据卷，并释放端口。
     */
    @Override
    public synchronized LabSession destroyMyInstance(
            Long userId,
            Long taskId) {

        if (userId == null || userId <= 0
                || taskId == null || taskId <= 0) {
            throw new IllegalArgumentException("用户或任务信息无效");
        }

        // 通过用户ID和任务ID双重条件查询，防止越权销毁。
        LabSession session = labSessionMapper.selectOne(
                new LambdaQueryWrapper<LabSession>()
                        .eq(LabSession::getUserId, userId)
                        .eq(LabSession::getTaskId, taskId)
                        .last("LIMIT 1")
        );

        if (session == null) {
            throw new IllegalArgumentException(
                    "当前任务没有属于你的靶场实例"
            );
        }

        if (STATUS_EXPIRED.equals(session.getStatus())) {
            throw new IllegalStateException(
                    "该靶场实例已经销毁"
            );
        }

        if (!STATUS_RUNNING.equals(session.getStatus())
                && !STATUS_STOPPED.equals(session.getStatus())
                && !STATUS_FAILED.equals(session.getStatus())) {
            throw new IllegalStateException(
                    "当前靶场状态不允许手动销毁，请稍后重试"
            );
        }

        String expectedProjectName = "lab_task_" + taskId;

        if (!expectedProjectName.equals(session.getInstanceKey())) {
            throw new IllegalStateException(
                    "实例名称与当前任务不匹配，拒绝销毁"
            );
        }

        if (session.getHostPort() == null) {
            throw new IllegalStateException(
                    "实例端口信息缺失，拒绝销毁"
            );
        }

        // 由配置根目录和任务ID生成唯一实例.env路径。
        Path instancesRoot = Paths.get(
                dockerLabProperties.getInstancesDir()
        ).toAbsolutePath().normalize();

        Path instanceDir = instancesRoot
                .resolve(expectedProjectName)
                .normalize();

        if (!instanceDir.startsWith(instancesRoot)
                || instanceDir.equals(instancesRoot)) {
            throw new IllegalStateException(
                    "实例目录校验失败，拒绝销毁"
            );
        }

        Path envFile = instanceDir.resolve(".env");

        // DockerComposeManager内部还会再次校验项目名、目录、
        // .env内容、端口范围，全部通过后才执行down --volumes。
        dockerComposeManager.destroyExpiredInstance(
                expectedProjectName,
                envFile,
                session.getHostPort()
        );

        // Docker销毁成功后，清除后端登录会话。
        dvwaSessionManager.removeSession(taskId);

        // Docker销毁成功后才更新数据库。
        session.setStatus(STATUS_EXPIRED);
        session.setHostPort(null);
        session.setWebContainerId(null);
        session.setDbContainerId(null);
        session.setAccessUrl(null);
        session.setStoppedAt(LocalDateTime.now());
        session.setLastError(null);

        int updated = labSessionMapper.updateById(session);

        if (updated != 1) {
            throw new IllegalStateException(
                    "靶场已销毁，但数据库状态更新失败，请联系管理员检查"
            );
        }

        return session;
    }
}
