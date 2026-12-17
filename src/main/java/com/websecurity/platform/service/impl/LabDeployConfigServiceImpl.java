
package com.websecurity.platform.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.websecurity.platform.entity.LabConfig;
import com.websecurity.platform.entity.LabDeployConfig;
import com.websecurity.platform.mapper.LabConfigMapper;
import com.websecurity.platform.mapper.LabDeployConfigMapper;
import com.websecurity.platform.service.LabDeployConfigService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class LabDeployConfigServiceImpl
        implements LabDeployConfigService {

    private final LabConfigMapper labConfigMapper;
    private final LabDeployConfigMapper deployConfigMapper;

    public LabDeployConfigServiceImpl(
            LabConfigMapper labConfigMapper,
            LabDeployConfigMapper deployConfigMapper) {

        this.labConfigMapper = labConfigMapper;
        this.deployConfigMapper = deployConfigMapper;
    }

    @Override
    public LabDeployConfig getByLabConfigId(Long labConfigId) {

        validateLabConfigId(labConfigId);

        return deployConfigMapper.selectOne(
                new LambdaQueryWrapper<LabDeployConfig>()
                        .eq(LabDeployConfig::getLabConfigId, labConfigId)
        );
    }

    @Override
    @Transactional
    public void saveOrUpdate(LabDeployConfig config) {

        if (config == null || config.getLabConfigId() == null) {
            throw new IllegalArgumentException("靶场配置ID不能为空");
        }

        LabConfig labConfig =
                labConfigMapper.selectById(config.getLabConfigId());

        if (labConfig == null) {
            throw new IllegalArgumentException("关联的靶场配置不存在");
        }

        if (!"DOCKER".equals(labConfig.getAccessMode())) {
            throw new IllegalArgumentException(
                    "只有DOCKER接入方式才能配置Docker部署信息"
            );
        }

        String deployType = config.getDeployType();

        if (deployType == null) {
            throw new IllegalArgumentException("部署类型不能为空");
        }

        deployType = deployType.trim().toUpperCase();

        if (!"IMAGE".equals(deployType)
                && !"COMPOSE".equals(deployType)) {
            throw new IllegalArgumentException(
                    "部署类型只能是IMAGE或COMPOSE"
            );
        }

        config.setDeployType(deployType);

        if ("IMAGE".equals(deployType)) {

            if (config.getImageConfig() == null
                    || config.getImageConfig().trim().isEmpty()) {
                throw new IllegalArgumentException("镜像部署配置不能为空");
            }

        } else {

            if (config.getComposeContent() == null
                    || config.getComposeContent().trim().isEmpty()) {
                throw new IllegalArgumentException(
                        "Docker Compose配置内容不能为空"
                );
            }

            if (config.getComposeContent().length() > 100000) {
                throw new IllegalArgumentException(
                        "Docker Compose配置内容不能超过100000个字符"
                );
            }
        }

        if (config.getComposeVersion() != null
                && config.getComposeVersion().length() > 30) {
            throw new IllegalArgumentException("Compose版本长度不合法");
        }

        if (config.getProjectName() != null
                && config.getProjectName().length() > 100) {
            throw new IllegalArgumentException("Compose项目名称过长");
        }

        LabDeployConfig old =
                getByLabConfigId(config.getLabConfigId());

        if (old == null) {
            config.setId(null);
        } else {
            config.setId(old.getId());
        }

        // 每次修改部署配置，都必须重新进行安全检查
        config.setConfigStatus("PENDING");
        config.setSecurityCheckResult(null);

        if (old == null) {
            deployConfigMapper.insert(config);
        } else {
            deployConfigMapper.updateById(config);
        }
    }

    private void validateLabConfigId(Long labConfigId) {

        if (labConfigId == null || labConfigId <= 0) {
            throw new IllegalArgumentException("靶场配置ID不合法");
        }
    }
}
