
package com.websecurity.platform.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.websecurity.platform.entity.Experiment;
import com.websecurity.platform.entity.LabConfig;
import com.websecurity.platform.entity.LabInstance;
import com.websecurity.platform.mapper.ExperimentMapper;
import com.websecurity.platform.mapper.LabConfigMapper;
import com.websecurity.platform.service.LabConfigService;
import com.websecurity.platform.mapper.LabInstanceMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;

@Service
public class LabConfigServiceImpl implements LabConfigService {

    private final LabConfigMapper labConfigMapper;
    private final ExperimentMapper experimentMapper;
    private final LabInstanceMapper labInstanceMapper;

    public LabConfigServiceImpl(
            LabConfigMapper labConfigMapper,
            ExperimentMapper experimentMapper,
            LabInstanceMapper labInstanceMapper) {

        this.labConfigMapper = labConfigMapper;
        this.experimentMapper = experimentMapper;
        this.labInstanceMapper = labInstanceMapper;
    }

    @Override
    public IPage<LabConfig> query(
            Integer pageNum,
            Integer pageSize,
            String keyword,
            String labType,
            String status) {

        int current = pageNum == null || pageNum < 1
                ? 1 : pageNum;

        int size = pageSize == null || pageSize < 1
                ? 10 : Math.min(pageSize, 100);

        LambdaQueryWrapper<LabConfig> wrapper =
                new LambdaQueryWrapper<>();

        wrapper.like(
                keyword != null && !keyword.trim().isEmpty(),
                LabConfig::getName,
                keyword == null ? null : keyword.trim()
        );

        wrapper.eq(
                labType != null && !labType.trim().isEmpty(),
                LabConfig::getLabType,
                labType == null ? null : labType.trim()
        );

        wrapper.eq(
                status != null && !status.trim().isEmpty(),
                LabConfig::getStatus,
                status == null ? null : status.trim()
        );

        wrapper.orderByDesc(LabConfig::getCreatedAt);

        return labConfigMapper.selectPage(
                new Page<>(current, size),
                wrapper
        );
    }

    @Override
    public LabConfig getById(Long id) {

        if (id == null || id <= 0) {
            throw new IllegalArgumentException("靶场配置ID不合法");
        }

        LabConfig config = labConfigMapper.selectById(id);

        if (config == null) {
            throw new IllegalArgumentException("靶场配置不存在");
        }

        return config;
    }

    @Override
    @Transactional
    public void add(LabConfig config, Long adminId) {

        validate(config);

        if (adminId == null || adminId <= 0) {
            throw new IllegalArgumentException("管理员信息无效");
        }

        Long count = labConfigMapper.selectCount(
                new LambdaQueryWrapper<LabConfig>()
                        .eq(LabConfig::getCode, config.getCode())
        );

        if (count != null && count > 0) {
            throw new IllegalArgumentException("靶场编码已经存在");
        }

        config.setId(null);
        config.setCreatedBy(adminId);

        // 新建配置默认处于草稿状态
        config.setStatus("DRAFT");

        labConfigMapper.insert(config);
    }

    @Override
    @Transactional
    public void update(LabConfig config) {

        if (config == null || config.getId() == null) {
            throw new IllegalArgumentException("靶场配置ID不能为空");
        }

        LabConfig old = getById(config.getId());

        validate(config);

        Long count = labConfigMapper.selectCount(
                new LambdaQueryWrapper<LabConfig>()
                        .eq(LabConfig::getCode, config.getCode())
                        .ne(LabConfig::getId, config.getId())
        );

        if (count != null && count > 0) {
            throw new IllegalArgumentException("靶场编码已经被使用");
        }

        // 保留原有状态和创建人
        config.setStatus(old.getStatus());
        config.setCreatedBy(old.getCreatedBy());

        labConfigMapper.updateById(config);
    }

    @Override
    @Transactional
    public void delete(Long id) {

        getById(id);

        Long experimentCount = experimentMapper.selectCount(
                new LambdaQueryWrapper<Experiment>()
                        .eq(Experiment::getLabConfigId, id)
        );

        if (experimentCount != null && experimentCount > 0) {
            throw new IllegalArgumentException(
                    "该靶场配置已经关联实验，不能删除"
            );
        }

        Long instanceCount = labInstanceMapper.selectCount(
                new LambdaQueryWrapper<LabInstance>()
                        .eq(LabInstance::getLabConfigId, id)
        );

        if (instanceCount != null && instanceCount > 0) {
            throw new IllegalArgumentException(
                    "该靶场配置存在运行实例记录，不能删除"
            );
        }

        labConfigMapper.deleteById(id);
    }

    /**
     * 启用 URL 接入靶场。
     * Docker 配置必须经过独立部署与安全检查流程，不能通过此接口启用。
     */
    @Override
    @Transactional
    public void enableUrlConfig(Long id) {

        LabConfig config = getById(id);

        if (!"URL".equalsIgnoreCase(config.getAccessMode())) {
            throw new IllegalArgumentException(
                    "当前仅允许启用 URL 接入靶场；Docker 配置需完成部署和安全检查"
            );
        }

        validateAccessUrl(config.getAccessUrl());

        labConfigMapper.update(
                null,
                new LambdaUpdateWrapper<LabConfig>()
                        .eq(LabConfig::getId, id)
                        .set(LabConfig::getStatus, "ENABLED")
        );
    }

    private void validate(LabConfig config) {

        if (config == null) {
            throw new IllegalArgumentException("靶场配置不能为空");
        }

        if (config.getName() == null
                || config.getName().trim().isEmpty()) {
            throw new IllegalArgumentException("靶场名称不能为空");
        }

        config.setName(config.getName().trim());

        if (config.getName().length() > 100) {
            throw new IllegalArgumentException("靶场名称不能超过100个字符");
        }

        if (config.getCode() == null
                || !config.getCode().matches("[A-Za-z0-9_-]{2,50}")) {
            throw new IllegalArgumentException(
                    "靶场编码只能包含字母、数字、下划线和连字符，长度2至50位"
            );
        }

        config.setCode(config.getCode().trim());

        if (config.getLabType() == null
                || config.getLabType().trim().isEmpty()
                || config.getLabType().trim().length() > 30) {
            throw new IllegalArgumentException("靶场类型不合法");
        }

        config.setLabType(config.getLabType().trim().toUpperCase());

        String mode = config.getAccessMode();

        if (mode == null) {
            throw new IllegalArgumentException("接入方式不能为空");
        }

        mode = mode.trim().toUpperCase();

        if (!"URL".equals(mode) && !"DOCKER".equals(mode)) {
            throw new IllegalArgumentException(
                    "接入方式只能是URL或DOCKER"
            );
        }

        config.setAccessMode(mode);

        if ("URL".equals(mode)) {
            validateAccessUrl(config.getAccessUrl());
        }

        if (config.getAccessUrl() != null
                && config.getAccessUrl().length() > 500) {
            throw new IllegalArgumentException("访问地址不能超过500个字符");
        }

        if (config.getDescription() != null
                && config.getDescription().length() > 5000) {
            throw new IllegalArgumentException("靶场说明内容过长");
        }
    }

    /**
     * 这里只校验URL格式，不主动访问目标地址。
     * 真正的SSRF防护需要在后续连接检测和代理层实现。
     */
    private void validateAccessUrl(String accessUrl) {

        if (accessUrl == null || accessUrl.trim().isEmpty()) {
            throw new IllegalArgumentException("URL接入方式必须填写访问地址");
        }

        try {
            URI uri = URI.create(accessUrl.trim());

            String scheme = uri.getScheme();

            if (uri.getHost() == null
                    || (!"http".equalsIgnoreCase(scheme)
                    && !"https".equalsIgnoreCase(scheme))) {
                throw new IllegalArgumentException(
                        "访问地址必须是有效的HTTP或HTTPS地址"
                );
            }

            if (uri.getUserInfo() != null) {
                throw new IllegalArgumentException(
                        "访问地址不能包含用户名或密码"
                );
            }

        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(
                    "访问地址格式不正确：" + e.getMessage()
            );
        }
    }
}
