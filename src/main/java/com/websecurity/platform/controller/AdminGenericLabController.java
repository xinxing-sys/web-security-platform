
package com.websecurity.platform.controller;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.websecurity.platform.common.ApiResponse;
import com.websecurity.platform.entity.LabCompatibility;
import com.websecurity.platform.entity.LabConfig;
import com.websecurity.platform.entity.LabDeployConfig;
import com.websecurity.platform.entity.LabInstance;
import com.websecurity.platform.entity.LabProxyConfig;
import com.websecurity.platform.entity.SysUser;
import com.websecurity.platform.service.GenericLabInstanceService;
import com.websecurity.platform.service.LabCompatibilityService;
import com.websecurity.platform.service.LabConfigService;
import com.websecurity.platform.service.LabDeployConfigService;
import com.websecurity.platform.service.LabProxyConfigService;
import jakarta.servlet.http.HttpSession;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 通用 Web 靶场管理接口
 *
 * 接口前缀：/api/admin/generic-labs
 *
 * 注意：
 * 1. Docker 部署配置仅保存，不执行 Docker 命令。
 * 2. 当前不开放靶场启用接口。
 * 3. 当前不开放手动写入兼容性检测结果的接口。
 */
@RestController
@RequestMapping("/api/admin/generic-labs")
public class AdminGenericLabController {

    private final LabConfigService labConfigService;
    private final LabDeployConfigService deployConfigService;
    private final LabProxyConfigService proxyConfigService;
    private final GenericLabInstanceService instanceService;
    private final LabCompatibilityService compatibilityService;

    public AdminGenericLabController(
            LabConfigService labConfigService,
            LabDeployConfigService deployConfigService,
            LabProxyConfigService proxyConfigService,
            GenericLabInstanceService instanceService,
            LabCompatibilityService compatibilityService) {

        this.labConfigService = labConfigService;
        this.deployConfigService = deployConfigService;
        this.proxyConfigService = proxyConfigService;
        this.instanceService = instanceService;
        this.compatibilityService = compatibilityService;
    }

    // =====================================================
    // 一、靶场基础配置
    // =====================================================

    /**
     * 分页查询靶场配置
     *
     * GET /api/admin/generic-labs/configs
     */
    @GetMapping("/configs")
    public ApiResponse<?> listConfigs(
            @RequestParam(required = false) Integer pageNum,
            @RequestParam(required = false) Integer pageSize,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String labType,
            @RequestParam(required = false) String status) {

        try {
            IPage<LabConfig> page = labConfigService.query(
                    pageNum,
                    pageSize,
                    keyword,
                    labType,
                    status
            );

            return ApiResponse.success(
                    "靶场配置查询成功",
                    page
            );

        } catch (Exception e) {
            return ApiResponse.error("查询靶场配置失败");
        }
    }

    /**
     * 查询靶场配置详情
     *
     * GET /api/admin/generic-labs/configs/{id}
     */
    @GetMapping("/configs/{id}")
    public ApiResponse<?> getConfig(
            @PathVariable Long id) {

        try {
            LabConfig config = labConfigService.getById(id);

            return ApiResponse.success(
                    "获取靶场配置成功",
                    config
            );

        } catch (IllegalArgumentException e) {
            return ApiResponse.error(e.getMessage());

        } catch (Exception e) {
            return ApiResponse.error("获取靶场配置失败");
        }
    }

    /**
     * 新增靶场配置
     *
     * POST /api/admin/generic-labs/configs
     */
    @PostMapping("/configs")
    public ApiResponse<?> addConfig(
            @RequestBody LabConfig config,
            HttpSession session) {

        try {
            SysUser admin = getAdmin(session);

            labConfigService.add(
                    config,
                    admin.getId()
            );

            return ApiResponse.success(
                    "新增靶场配置成功，当前状态为草稿",
                    null
            );

        } catch (IllegalArgumentException e) {
            return ApiResponse.error(e.getMessage());

        } catch (Exception e) {
            return ApiResponse.error("新增靶场配置失败");
        }
    }

    /**
     * 修改靶场配置
     *
     * PUT /api/admin/generic-labs/configs/{id}
     */
    @PutMapping("/configs/{id}")
    public ApiResponse<?> updateConfig(
            @PathVariable Long id,
            @RequestBody LabConfig config) {

        try {
            if (id == null || id <= 0) {
                throw new IllegalArgumentException(
                        "靶场配置ID不合法"
                );
            }

            config.setId(id);

            labConfigService.update(config);

            return ApiResponse.success(
                    "修改靶场配置成功",
                    labConfigService.getById(id)
            );

        } catch (IllegalArgumentException e) {
            return ApiResponse.error(e.getMessage());

        } catch (Exception e) {
            return ApiResponse.error("修改靶场配置失败");
        }
    }

    /**
     * 启用 URL 接入靶场配置。
     *
     * POST /api/admin/generic-labs/configs/{id}/enable
     * 仅管理员可操作；Docker 配置不允许通过此接口启用。
     */
    @PostMapping("/configs/{id}/enable")
    public ApiResponse<?> enableUrlConfig(
            @PathVariable Long id,
            HttpSession session) {

        try {
            getAdmin(session);
            labConfigService.enableUrlConfig(id);

            return ApiResponse.success(
                    "URL 靶场配置已启用，可在实验发布页面选择",
                    labConfigService.getById(id)
            );

        } catch (IllegalArgumentException e) {
            return ApiResponse.error(e.getMessage());

        } catch (Exception e) {
            return ApiResponse.error("启用靶场配置失败");
        }
    }

    /**
     * 删除靶场配置
     *
     * DELETE /api/admin/generic-labs/configs/{id}
     */
    @DeleteMapping("/configs/{id}")
    public ApiResponse<?> deleteConfig(
            @PathVariable Long id) {

        try {
            labConfigService.delete(id);

            return ApiResponse.success(
                    "删除靶场配置成功",
                    null
            );

        } catch (IllegalArgumentException e) {
            return ApiResponse.error(e.getMessage());

        } catch (Exception e) {
            return ApiResponse.error("删除靶场配置失败");
        }
    }

    // =====================================================
    // 二、Docker 部署配置
    // =====================================================

    /**
     * 查询 Docker 部署配置
     *
     * GET /api/admin/generic-labs/configs/{id}/deploy-config
     */
    @GetMapping("/configs/{id}/deploy-config")
    public ApiResponse<?> getDeployConfig(
            @PathVariable Long id) {

        try {
            // 先确认基础靶场配置存在
            labConfigService.getById(id);

            LabDeployConfig config =
                    deployConfigService.getByLabConfigId(id);

            return ApiResponse.success(
                    "获取 Docker 部署配置成功",
                    config
            );

        } catch (IllegalArgumentException e) {
            return ApiResponse.error(e.getMessage());

        } catch (Exception e) {
            return ApiResponse.error("获取 Docker 部署配置失败");
        }
    }

    /**
     * 保存 Docker 部署配置
     *
     * PUT /api/admin/generic-labs/configs/{id}/deploy-config
     *
     * 这里只保存配置，不会执行 Docker。
     */
    @PutMapping("/configs/{id}/deploy-config")
    public ApiResponse<?> saveDeployConfig(
            @PathVariable Long id,
            @RequestBody LabDeployConfig config) {

        try {
            if (id == null || id <= 0) {
                throw new IllegalArgumentException(
                        "靶场配置ID不合法"
                );
            }

            // 不允许前端自行指定关联的靶场ID
            config.setLabConfigId(id);

            deployConfigService.saveOrUpdate(config);

            return ApiResponse.success(
                    "Docker 部署配置保存成功，等待安全检查",
                    deployConfigService.getByLabConfigId(id)
            );

        } catch (IllegalArgumentException e) {
            return ApiResponse.error(e.getMessage());

        } catch (Exception e) {
            return ApiResponse.error("保存 Docker 部署配置失败");
        }
    }

    // =====================================================
    // 三、靶场代理配置
    // =====================================================

    /**
     * 查询代理配置
     *
     * GET /api/admin/generic-labs/configs/{id}/proxy-config
     */
    @GetMapping("/configs/{id}/proxy-config")
    public ApiResponse<?> getProxyConfig(
            @PathVariable Long id) {

        try {
            labConfigService.getById(id);

            LabProxyConfig config =
                    proxyConfigService.getByLabConfigId(id);

            return ApiResponse.success(
                    "获取代理配置成功",
                    config
            );

        } catch (IllegalArgumentException e) {
            return ApiResponse.error(e.getMessage());

        } catch (Exception e) {
            return ApiResponse.error("获取代理配置失败");
        }
    }

    /**
     * 保存代理配置
     *
     * PUT /api/admin/generic-labs/configs/{id}/proxy-config
     *
     * 这里只保存代理参数，不执行实际代理转发。
     */
    @PutMapping("/configs/{id}/proxy-config")
    public ApiResponse<?> saveProxyConfig(
            @PathVariable Long id,
            @RequestBody LabProxyConfig config) {

        try {
            if (id == null || id <= 0) {
                throw new IllegalArgumentException(
                        "靶场配置ID不合法"
                );
            }

            config.setLabConfigId(id);

            proxyConfigService.saveOrUpdate(config);

            return ApiResponse.success(
                    "代理配置保存成功",
                    proxyConfigService.getByLabConfigId(id)
            );

        } catch (IllegalArgumentException e) {
            return ApiResponse.error(e.getMessage());

        } catch (Exception e) {
            return ApiResponse.error("保存代理配置失败");
        }
    }

    // =====================================================
    // 四、通用靶场实例
    // =====================================================

    /**
     * 分页查询通用靶场实例
     *
     * GET /api/admin/generic-labs/instances
     */
    @GetMapping("/instances")
    public ApiResponse<?> listInstances(
            @RequestParam(required = false) Integer pageNum,
            @RequestParam(required = false) Integer pageSize,
            @RequestParam(required = false) Long labConfigId,
            @RequestParam(required = false) String status) {

        try {
            IPage<LabInstance> page = instanceService.query(
                    pageNum,
                    pageSize,
                    labConfigId,
                    status
            );

            return ApiResponse.success(
                    "靶场实例查询成功",
                    page
            );

        } catch (Exception e) {
            return ApiResponse.error("查询靶场实例失败");
        }
    }

    /**
     * 查询实例详情
     *
     * GET /api/admin/generic-labs/instances/{id}
     */
    @GetMapping("/instances/{id}")
    public ApiResponse<?> getInstance(
            @PathVariable Long id) {

        try {
            LabInstance instance =
                    instanceService.getById(id);

            return ApiResponse.success(
                    "获取实例详情成功",
                    instance
            );

        } catch (IllegalArgumentException e) {
            return ApiResponse.error(e.getMessage());

        } catch (Exception e) {
            return ApiResponse.error("获取实例详情失败");
        }
    }

    /**
     * 创建待部署实例记录
     *
     * POST /api/admin/generic-labs/configs/{id}/instances
     *
     * 注意：这里只创建数据库记录，不会启动 Docker。
     */
    @PostMapping("/configs/{id}/instances")
    public ApiResponse<?> createInstance(
            @PathVariable Long id) {

        try {
            LabInstance instance =
                    instanceService.createPending(id);

            return ApiResponse.success(
                    "待部署实例记录创建成功，当前状态为 CREATING",
                    instance
            );

        } catch (IllegalArgumentException e) {
            return ApiResponse.error(e.getMessage());

        } catch (Exception e) {
            return ApiResponse.error("创建靶场实例失败");
        }
    }

    // =====================================================
    // 五、兼容性检测历史
    // =====================================================

    /**
     * 查询靶场兼容性检测历史
     *
     * GET /api/admin/generic-labs/configs/{id}/compatibility
     *
     * 只允许查询，不允许通过普通接口伪造检测通过记录。
     */
    @GetMapping("/configs/{id}/compatibility")
    public ApiResponse<?> listCompatibility(
            @PathVariable Long id) {

        try {
            labConfigService.getById(id);

            List<LabCompatibility> records =
                    compatibilityService.listByLabConfigId(id);

            return ApiResponse.success(
                    "兼容性检测记录查询成功",
                    records
            );

        } catch (IllegalArgumentException e) {
            return ApiResponse.error(e.getMessage());

        } catch (Exception e) {
            return ApiResponse.error("查询兼容性检测记录失败");
        }
    }

    // =====================================================
    // 六、管理员身份辅助方法
    // =====================================================

    /**
     * 从 Session 获取当前管理员。
     *
     * 管理员ID由后端获取，不接受前端传入。
     */
    private SysUser getAdmin(HttpSession session) {

        Object loginUser = session.getAttribute("loginUser");

        if (!(loginUser instanceof SysUser)) {
            throw new IllegalArgumentException(
                    "请先登录管理员账号"
            );
        }

        SysUser admin = (SysUser) loginUser;

        if (!"ADMIN".equals(admin.getRole())
                || admin.getId() == null) {

            throw new IllegalArgumentException(
                    "当前用户不是有效的管理员"
            );
        }

        return admin;
    }
}
