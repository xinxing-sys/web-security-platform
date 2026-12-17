
package com.websecurity.platform.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.websecurity.platform.entity.LabCompatibility;
import com.websecurity.platform.mapper.LabCompatibilityMapper;
import com.websecurity.platform.mapper.LabConfigMapper;
import com.websecurity.platform.service.LabCompatibilityService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Service
public class LabCompatibilityServiceImpl
        implements LabCompatibilityService {

    private final LabConfigMapper labConfigMapper;
    private final LabCompatibilityMapper compatibilityMapper;

    public LabCompatibilityServiceImpl(
            LabConfigMapper labConfigMapper,
            LabCompatibilityMapper compatibilityMapper) {

        this.labConfigMapper = labConfigMapper;
        this.compatibilityMapper = compatibilityMapper;
    }

    @Override
    public List<LabCompatibility> listByLabConfigId(Long labConfigId) {

        validateLabConfig(labConfigId);

        return compatibilityMapper.selectList(
                new LambdaQueryWrapper<LabCompatibility>()
                        .eq(
                                LabCompatibility::getLabConfigId,
                                labConfigId
                        )
                        .orderByDesc(LabCompatibility::getCheckedAt)
        );
    }

    @Override
    @Transactional
    public void record(LabCompatibility compatibility) {

        if (compatibility == null) {
            throw new IllegalArgumentException("检测记录不能为空");
        }

        validateLabConfig(compatibility.getLabConfigId());

        String type = compatibility.getCheckType();

        if (type == null) {
            throw new IllegalArgumentException("检测类型不能为空");
        }

        type = type.trim().toUpperCase();

        if (!"CONNECTIVITY".equals(type)
                && !"PROXY".equals(type)
                && !"STATIC_RESOURCE".equals(type)
                && !"LOGIN".equals(type)) {
            throw new IllegalArgumentException("检测类型不合法");
        }

        String status = compatibility.getCheckStatus();

        if (status == null) {
            throw new IllegalArgumentException("检测状态不能为空");
        }

        status = status.trim().toUpperCase();

        if (!"PASSED".equals(status)
                && !"FAILED".equals(status)
                && !"WARNING".equals(status)) {
            throw new IllegalArgumentException("检测状态不合法");
        }

        compatibility.setCheckType(type);
        compatibility.setCheckStatus(status);
        compatibility.setId(null);

        if (compatibility.getCheckedAt() == null) {
            compatibility.setCheckedAt(LocalDateTime.now());
        }

        compatibilityMapper.insert(compatibility);
    }

    private void validateLabConfig(Long labConfigId) {

        if (labConfigId == null || labConfigId <= 0) {
            throw new IllegalArgumentException("靶场配置ID不合法");
        }

        if (labConfigMapper.selectById(labConfigId) == null) {
            throw new IllegalArgumentException("靶场配置不存在");
        }
    }
}
