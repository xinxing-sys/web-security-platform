
package com.websecurity.platform.controller;

import com.websecurity.platform.common.ApiResponse;
import com.websecurity.platform.entity.LabSession;
import com.websecurity.platform.entity.SysUser;
import com.websecurity.platform.service.LabInstanceService;
import com.websecurity.platform.service.LabRenewalService;
import com.websecurity.platform.service.LabSessionService;
import com.websecurity.platform.vo.LabSessionVO;
import jakarta.servlet.http.HttpSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/labs")
public class LabInstanceController {

    private static final Logger log =
            LoggerFactory.getLogger(LabInstanceController.class);

    private final LabInstanceService labInstanceService;
    private final LabSessionService labSessionService;
    private final LabRenewalService labRenewalService;

    public LabInstanceController(
            LabInstanceService labInstanceService,
            LabSessionService labSessionService,
            LabRenewalService labRenewalService) {

        this.labInstanceService = labInstanceService;
        this.labSessionService = labSessionService;
        this.labRenewalService = labRenewalService;
    }

    /**
     * 启动或复用当前学生实验任务对应的DVWA实例。
     */
    @PostMapping("/tasks/{taskId}/start")
    public ApiResponse<LabSessionVO> start(
            @PathVariable Long taskId,
            HttpSession session) {

        try {
            SysUser user = getStudent(session);

            LabSession labSession =
                    labInstanceService.startOrReuse(
                            user.getId(),
                            taskId
                    );

            return ApiResponse.success(
                    "DVWA靶场启动成功",
                    LabSessionVO.fromEntity(labSession)
            );

        } catch (IllegalArgumentException | IllegalStateException e) {
            return ApiResponse.error(e.getMessage());

        } catch (Exception e) {
            log.error("启动DVWA靶场时发生未处理异常，taskId={}", taskId, e);

            return ApiResponse.error(
                    "DVWA靶场启动失败，请查看服务端日志获取详细原因"
            );
        }
    }

    /**
     * 查询当前学生指定任务的靶场实例。
     */
    @GetMapping("/tasks/{taskId}")
    public ApiResponse<LabSessionVO> getMySession(
            @PathVariable Long taskId,
            HttpSession session) {

        try {
            SysUser user = getStudent(session);

            LabSession labSession =
                    labSessionService.getMySession(
                            user.getId(),
                            taskId
                    );

            if (labSession == null) {
                return ApiResponse.error(
                        "当前实验任务尚未创建靶场实例"
                );
            }

            return ApiResponse.success(
                    "查询成功",
                    LabSessionVO.fromEntity(labSession)
            );

        } catch (IllegalArgumentException | IllegalStateException e) {
            return ApiResponse.error(e.getMessage());

        } catch (Exception e) {
            return ApiResponse.error("查询靶场实例失败");
        }
    }

    /**
     * 延长当前学生靶场实例的有效期。
     */
    @PostMapping("/tasks/{taskId}/renew")
    public ApiResponse<LabSessionVO> renew(
            @PathVariable Long taskId,
            HttpSession session) {

        try {
            SysUser user = getStudent(session);

            LabSession labSession =
                    labRenewalService.renew(
                            user.getId(),
                            taskId
                    );

            return ApiResponse.success(
                    "靶场续期成功，有效期已延长1小时",
                    LabSessionVO.fromEntity(labSession)
            );

        } catch (IllegalArgumentException | IllegalStateException e) {
            return ApiResponse.error(e.getMessage());

        } catch (Exception e) {
            return ApiResponse.error(
                    "靶场续期失败，请稍后重试"
            );
        }
    }

    /**
     * 手动销毁当前学生指定任务的靶场实例。
     */
    @PostMapping("/tasks/{taskId}/destroy")
    public ApiResponse<LabSessionVO> destroy(
            @PathVariable Long taskId,
            HttpSession session) {

        try {
            SysUser user = getStudent(session);

            LabSession labSession =
                    labInstanceService.destroyMyInstance(
                            user.getId(),
                            taskId
                    );

            return ApiResponse.success(
                    "靶场环境已成功销毁，实例数据卷已删除",
                    LabSessionVO.fromEntity(labSession)
            );

        } catch (IllegalArgumentException | IllegalStateException e) {
            return ApiResponse.error(e.getMessage());

        } catch (Exception e) {
            return ApiResponse.error(
                    "靶场销毁失败，实例信息已保留，请检查Docker服务"
            );
        }
    }

    /**
     * 获取当前登录学生。
     */
    private SysUser getStudent(HttpSession session) {

        Object loginUser = session.getAttribute("loginUser");

        if (!(loginUser instanceof SysUser)) {
            throw new IllegalArgumentException("请先登录");
        }

        SysUser user = (SysUser) loginUser;

        if (!"STUDENT".equals(user.getRole())) {
            throw new IllegalArgumentException(
                    "只有学生用户可以操作实验靶场"
            );
        }

        if (user.getId() == null) {
            throw new IllegalArgumentException(
                    "用户信息无效，请重新登录"
            );
        }

        return user;
    }
}
