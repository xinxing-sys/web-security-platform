
package com.websecurity.platform.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.websecurity.platform.entity.LabConfig;
import com.websecurity.platform.entity.LabProxyConfig;
import com.websecurity.platform.mapper.LabConfigMapper;
import com.websecurity.platform.mapper.LabProxyConfigMapper;
import com.websecurity.platform.service.LabProxyConfigService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class LabProxyConfigServiceImpl
        implements LabProxyConfigService {

    private final LabConfigMapper labConfigMapper;
    private final LabProxyConfigMapper proxyConfigMapper;

    public LabProxyConfigServiceImpl(
            LabConfigMapper labConfigMapper,
            LabProxyConfigMapper proxyConfigMapper) {

        this.labConfigMapper = labConfigMapper;
        this.proxyConfigMapper = proxyConfigMapper;
    }

    @Override
    public LabProxyConfig getByLabConfigId(Long labConfigId) {

        validateId(labConfigId);

        return proxyConfigMapper.selectOne(
                new LambdaQueryWrapper<LabProxyConfig>()
                        .eq(LabProxyConfig::getLabConfigId, labConfigId)
        );
    }

    @Override
    @Transactional
    public void saveOrUpdate(LabProxyConfig config) {

        if (config == null) {
            throw new IllegalArgumentException("代理配置不能为空");
        }

        validateId(config.getLabConfigId());

        LabConfig labConfig =
                labConfigMapper.selectById(config.getLabConfigId());

        if (labConfig == null) {
            throw new IllegalArgumentException("靶场配置不存在");
        }

        if (config.getProxyEnabled() == null) {
            config.setProxyEnabled(true);
        }

        if (config.getAdapterType() == null
                || config.getAdapterType().trim().isEmpty()) {
            config.setAdapterType("GENERIC");
        }

        String adapter = config.getAdapterType()
                .trim().toUpperCase();

        if (!"GENERIC".equals(adapter)
                && !"DVWA".equals(adapter)
                && !"JUICE_SHOP".equals(adapter)
                && !"CUSTOM".equals(adapter)) {
            throw new IllegalArgumentException("代理适配器类型不合法");
        }

        config.setAdapterType(adapter);

        validatePath(config.getBasePath(), "平台代理基础路径", true);
        validatePath(config.getUpstreamPath(), "上游路径", true);

        LabProxyConfig old =
                getByLabConfigId(config.getLabConfigId());

        if (old == null) {
            config.setId(null);
            proxyConfigMapper.insert(config);
        } else {
            config.setId(old.getId());
            proxyConfigMapper.updateById(config);
        }
    }

    private void validatePath(
            String path,
            String fieldName,
            boolean required) {

        if (path == null || path.trim().isEmpty()) {

            if (required) {
                throw new IllegalArgumentException(fieldName + "不能为空");
            }

            return;
        }

        String value = path.trim();

        if (value.length() > 500
                || !value.startsWith("/")
                || value.contains("..")
                || value.contains("\\")
                || value.contains("?")
                || value.contains("#")) {
            throw new IllegalArgumentException(fieldName + "格式不合法");
        }
    }

    private void validateId(Long id) {

        if (id == null || id <= 0) {
            throw new IllegalArgumentException("靶场配置ID不合法");
        }
    }
}
