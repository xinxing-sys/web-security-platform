
package com.websecurity.platform.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.websecurity.platform.common.ApiResponse;
import com.websecurity.platform.entity.LabSession;
import com.websecurity.platform.entity.SysUser;
import com.websecurity.platform.mapper.LabSessionMapper;
import com.websecurity.platform.service.impl.DockerComposeManager;
import com.websecurity.platform.vo.AdminLabSessionVO;
import jakarta.servlet.http.HttpSession;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@RestController
@RequestMapping("/api/admin/labs")
public class AdminLabController {

    private static final String RUNNING = "RUNNING";
    private static final String STARTING = "STARTING";
    private static final String STOPPING = "STOPPING";
    private static final String STOPPED = "STOPPED";
    private static final String FAILED = "FAILED";
    private static final String EXPIRED = "EXPIRED";

    private final LabSessionMapper labSessionMapper;
    private final DockerComposeManager dockerComposeManager;

    public AdminLabController(
            LabSessionMapper labSessionMapper,
            DockerComposeManager dockerComposeManager) {
        this.labSessionMapper = labSessionMapper;
        this.dockerComposeManager = dockerComposeManager;
    }

    /**
     * 查询所有靶场实例。
     */
    @GetMapping
    public ApiResponse<List<AdminLabSessionVO>> list(HttpSession session) {
        try {
            requireAdmin(session);

            List<LabSession> sessions = labSessionMapper.selectList(
                    new LambdaQueryWrapper<LabSession>()
                            .orderByDesc(LabSession::getCreatedAt)
            );

            List<AdminLabSessionVO> result = new ArrayList<>();

            for (LabSession item : sessions) {
                boolean webRunning =
                        dockerComposeManager.isContainerRunning(
                                item.getWebContainerId()
                        );

                boolean dbRunning =
                        dockerComposeManager.isContainerRunning(
                                item.getDbContainerId()
                        );

                result.add(AdminLabSessionVO.fromEntity(
                        item,
                        webRunning,
                        dbRunning
                ));
            }

            return ApiResponse.success("靶场实例列表查询成功", result);

        } catch (IllegalArgumentException e) {
            return ApiResponse.error(e.getMessage());
        } catch (Exception e) {
            return ApiResponse.error("查询靶场实例列表失败：" + e.getMessage());
        }
    }

    /**
     * 停止实例：只允许 RUNNING 状态。
     * Docker Compose stop 会停止容器，但保留容器、网络和数据卷。
     */
    @PostMapping("/{id}/stop")
    public ApiResponse<Void> stop(
            @PathVariable Long id,
            HttpSession session) {

        boolean locked = false;
        LabSession labSession = null;

        try {
            requireAdmin(session);
            validateId(id);

            labSession = getSession(id);
            validateDv​​waInstance(labSession);

            if (!RUNNING.equals(labSession.getStatus())) {
                throw new IllegalArgumentException(
                        "只有运行中的实例可以执行停止操作，当前状态："
                                + labSession.getStatus()
                );
            }

            // 原子地将 RUNNING 改为 STOPPING，防止重复操作。
            locked = changeStatus(id, RUNNING, STOPPING);

            if (!locked) {
                throw new IllegalArgumentException(
                        "实例状态已发生变化，请刷新列表后重试"
                );
            }

            String projectName = expectedProjectName(labSession);

            Path envFile = dockerComposeManager.prepareInstance(
                    projectName,
                    labSession.getHostPort()
            );

            dockerComposeManager.stop(projectName, envFile);

            labSession.setStatus(STOPPED);
            labSession.setStoppedAt(LocalDateTime.now());
            labSession.setLastError(null);
            labSessionMapper.updateById(labSession);

            return ApiResponse.success(
                    "靶场实例已停止，容器、网络和数据卷均已保留",
                    null
            );

        } catch (Exception e) {
            if (locked && labSession != null) {
                markFailed(labSession, "停止实例失败：" + errorMessage(e));
            }
            return ApiResponse.error(messageFor(e, "停止靶场实例失败"));
        }
    }

    /**
     * 重新启动实例：只允许 STOPPED 或 FAILED 状态。
     */
    @PostMapping("/{id}/restart")
    public ApiResponse<Void> restart(
            @PathVariable Long id,
            HttpSession session) {

        boolean locked = false;
        LabSession labSession = null;

        try {
            requireAdmin(session);
            validateId(id);

            labSession = getSession(id);
            validateDv​​waInstance(labSession);

            String oldStatus = labSession.getStatus();

            if (!STOPPED.equals(oldStatus) && !FAILED.equals(oldStatus)) {
                throw new IllegalArgumentException(
                        "只有已停止或启动失败的实例可以重新启动，当前状态："
                                + oldStatus
                );
            }

            locked = changeStatus(id, oldStatus, STARTING);

            if (!locked) {
                throw new IllegalArgumentException(
                        "实例状态已发生变化，请刷新列表后重试"
                );
            }

            String projectName = expectedProjectName(labSession);

            Path envFile = dockerComposeManager.prepareInstance(
                    projectName,
                    labSession.getHostPort()
            );

            dockerComposeManager.start(projectName, envFile);

            String webContainerId = dockerComposeManager.getContainerId(
                    projectName, envFile, "dvwa"
            );

            String dbContainerId = dockerComposeManager.getContainerId(
                    projectName, envFile, "db"
            );

            if (webContainerId == null || dbContainerId == null) {
                throw new IllegalStateException("未能获取完整的容器ID");
            }

            dockerComposeManager.waitForWebContainer(webContainerId);

            if (!dockerComposeManager.isContainerRunning(dbContainerId)) {
                throw new IllegalStateException("DVWA数据库容器未正常运行");
            }

            dockerComposeManager.waitForHttp(
                    "http://127.0.0.1:"
                            + labSession.getHostPort()
                            + "/setup.php"
            );

            labSession.setWebContainerId(webContainerId);
            labSession.setDbContainerId(dbContainerId);
            labSession.setAccessUrl(
                    "http://localhost:" + labSession.getHostPort()
            );
            labSession.setStatus(RUNNING);
            labSession.setStartedAt(LocalDateTime.now());
            labSession.setStoppedAt(null);
            labSession.setLastError(null);

            labSessionMapper.updateById(labSession);

            return ApiResponse.success("靶场实例重新启动成功", null);

        } catch (Exception e) {
            if (locked && labSession != null) {
                markFailed(labSession, "重新启动实例失败：" + errorMessage(e));
            }
            return ApiResponse.error(messageFor(e, "重新启动靶场实例失败"));
        }
    }

    /**
     * 手动回收实例：允许 RUNNING、STOPPED、FAILED 状态。
     * 删除容器和网络，但保留数据库数据卷及实例记录。
     */
    @PostMapping("/{id}/reclaim")
    public ApiResponse<Void> reclaim(
            @PathVariable Long id,
            HttpSession session) {

        boolean locked = false;
        LabSession labSession = null;

        try {
            requireAdmin(session);
            validateId(id);

            labSession = getSession(id);
            validateDv​​waInstance(labSession);

            String oldStatus = labSession.getStatus();

            if (!RUNNING.equals(oldStatus)
                    && !STOPPED.equals(oldStatus)
                    && !FAILED.equals(oldStatus)) {
                throw new IllegalArgumentException(
                        "当前状态不允许回收，当前状态：" + oldStatus
                );
            }

            locked = changeStatus(id, oldStatus, STOPPING);

            if (!locked) {
                throw new IllegalArgumentException(
                        "实例状态已发生变化，请刷新列表后重试"
                );
            }

            String projectName = expectedProjectName(labSession);

            Path envFile = dockerComposeManager.prepareInstance(
                    projectName,
                    labSession.getHostPort()
            );

            dockerComposeManager.reclaim(projectName, envFile);

            labSession.setStatus(STOPPED);
            labSession.setStoppedAt(LocalDateTime.now());
            labSession.setWebContainerId(null);
            labSession.setDbContainerId(null);
            labSession.setLastError(null);

            labSessionMapper.updateById(labSession);

            return ApiResponse.success(
                    "实例容器和网络已回收，数据库数据卷及实例记录已保留",
                    null
            );

        } catch (Exception e) {
            if (locked && labSession != null) {
                markFailed(labSession, "回收实例失败：" + errorMessage(e));
            }
            return ApiResponse.error(messageFor(e, "回收靶场实例失败"));
        }
    }

    /**
     * 使用数据库条件更新实现原子状态转换。
     * 只有数据库中的状态仍等于 expectedStatus 时才允许更新。
     */
    private boolean changeStatus(
            Long id,
            String expectedStatus,
            String newStatus) {

        int rows = labSessionMapper.update(
                null,
                new LambdaUpdateWrapper<LabSession>()
                        .eq(LabSession::getId, id)
                        .eq(LabSession::getStatus, expectedStatus)
                        .set(LabSession::getStatus, newStatus)
        );

        return rows == 1;
    }

    /**
     * 操作失败后记录 FAILED 状态和错误原因。
     */
    private void markFailed(LabSession labSession, String message) {
        labSession.setStatus(FAILED);
        labSession.setLastError(message);
        labSessionMapper.updateById(labSession);
    }

    private LabSession getSession(Long id) {
        LabSession item = labSessionMapper.selectById(id);

        if (item == null) {
            throw new IllegalArgumentException("靶场实例记录不存在");
        }

        return item;
    }

    private void validateId(Long id) {
        if (id == null || id <= 0) {
            throw new IllegalArgumentException("实例ID不合法");
        }
    }

    /**
     * 校验实例类型和必要字段。
     */
    private void validateDv​​waInstance(LabSession item) {
        if (!"DVWA".equals(item.getLabType())) {
            throw new IllegalArgumentException("当前实例类型不支持此操作");
        }

        if (item.getTaskId() == null || item.getHostPort() == null) {
            throw new IllegalArgumentException("实例记录缺少必要信息");
        }

        if (item.getInstanceKey() == null
                || !item.getInstanceKey().equals(
                "lab_task_" + item.getTaskId())) {
            throw new IllegalArgumentException(
                    "实例项目名称与任务记录不匹配"
            );
        }
    }

    private String expectedProjectName(LabSession item) {
        return "lab_task_" + item.getTaskId();
    }

    private String errorMessage(Exception e) {
        String message = e.getMessage();

        if (message == null || message.isBlank()) {
            return e.getClass().getSimpleName();
        }

        return message;
    }

    private String messageFor(Exception e, String prefix) {
        if (e instanceof IllegalArgumentException) {
            return e.getMessage();
        }

        return prefix + "：" + errorMessage(e);
    }

    /**
     * 管理员身份校验。
     */
    private void requireAdmin(HttpSession session) {
        Object loginUser = session.getAttribute("loginUser");

        if (!(loginUser instanceof SysUser)) {
            throw new IllegalArgumentException("请先登录管理员账号");
        }

        SysUser user = (SysUser) loginUser;

        if (!"ADMIN".equals(user.getRole())) {
            throw new IllegalArgumentException("只有管理员可以管理靶场实例");
        }

        if (user.getId() == null) {
            throw new IllegalArgumentException("管理员信息无效，请重新登录");
        }
    }
}
