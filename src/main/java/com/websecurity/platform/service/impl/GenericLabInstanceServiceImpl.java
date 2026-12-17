
package com.websecurity.platform.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.websecurity.platform.entity.LabConfig;
import com.websecurity.platform.entity.LabInstance;
import com.websecurity.platform.mapper.LabConfigMapper;
import com.websecurity.platform.mapper.LabInstanceMapper;
import com.websecurity.platform.service.GenericLabInstanceService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.UUID;

@Service
public class GenericLabInstanceServiceImpl
        implements GenericLabInstanceService {

    private final LabConfigMapper labConfigMapper;
    private final LabInstanceMapper labInstanceMapper;

    public GenericLabInstanceServiceImpl(
            LabConfigMapper labConfigMapper,
            LabInstanceMapper labInstanceMapper) {

        this.labConfigMapper = labConfigMapper;
        this.labInstanceMapper = labInstanceMapper;
    }

    @Override
    public IPage<LabInstance> query(
            Integer pageNum,
            Integer pageSize,
            Long labConfigId,
            String status) {

        int current = pageNum == null || pageNum < 1
                ? 1 : pageNum;

        int size = pageSize == null || pageSize < 1
                ? 10 : Math.min(pageSize, 100);

        LambdaQueryWrapper<LabInstance> wrapper =
                new LambdaQueryWrapper<>();

        wrapper.eq(
                labConfigId != null,
                LabInstance::getLabConfigId,
                labConfigId
        );

        wrapper.eq(
                status != null && !status.trim().isEmpty(),
                LabInstance::getStatus,
                status == null ? null : status.trim()
        );

        wrapper.orderByDesc(LabInstance::getCreatedAt);

        return labInstanceMapper.selectPage(
                new Page<>(current, size),
                wrapper
        );
    }

    @Override
    public LabInstance getById(Long id) {

        if (id == null || id <= 0) {
            throw new IllegalArgumentException("实例ID不合法");
        }

        LabInstance instance = labInstanceMapper.selectById(id);

        if (instance == null) {
            throw new IllegalArgumentException("通用靶场实例不存在");
        }

        return instance;
    }

    @Override
    @Transactional
    public LabInstance createPending(Long labConfigId) {

        if (labConfigId == null || labConfigId <= 0) {
            throw new IllegalArgumentException("靶场配置ID不合法");
        }

        LabConfig config = labConfigMapper.selectById(labConfigId);

        if (config == null) {
            throw new IllegalArgumentException("靶场配置不存在");
        }

        if (!"ENABLED".equals(config.getStatus())) {
            throw new IllegalArgumentException(
                    "只有启用状态的靶场配置才能创建实例"
            );
        }

        LabInstance instance = new LabInstance();

        instance.setLabConfigId(labConfigId);

        // 生成唯一实例标识
        instance.setInstanceKey(
                "generic_" + UUID.randomUUID().toString().replace("-", "")
        );

        // 新实例只创建数据库记录，不启动Docker
        instance.setStatus("CREATING");

        instance.setCreatedAt(LocalDateTime.now());

        labInstanceMapper.insert(instance);

        return instance;
    }

    @Override
    @Transactional
    public void updateStatus(
            Long id,
            String status,
            String errorMessage) {

        LabInstance instance = getById(id);

        if (status == null || status.trim().isEmpty()) {
            throw new IllegalArgumentException("实例状态不能为空");
        }

        status = status.trim().toUpperCase();

        if (!isValidTransition(instance.getStatus(), status)) {
            throw new IllegalArgumentException(
                    "不允许从 "
                            + instance.getStatus()
                            + " 变更为 "
                            + status
            );
        }

        LocalDateTime now = LocalDateTime.now();

        instance.setStatus(status);

        if ("RUNNING".equals(status)) {
            instance.setStartedAt(now);
            instance.setStoppedAt(null);
            instance.setLastError(null);
        }

        if ("STOPPED".equals(status)
                || "EXPIRED".equals(status)) {
            instance.setStoppedAt(now);
        }

        if ("FAILED".equals(status)) {
            instance.setLastError(errorMessage);
        }

        labInstanceMapper.updateById(instance);
    }

    /**
     * 校验实例状态流转。
     */
    private boolean isValidTransition(
            String oldStatus,
            String newStatus) {

        if (oldStatus == null || newStatus == null) {
            return false;
        }

        return switch (oldStatus) {

            case "CREATING" ->
                    "STARTING".equals(newStatus)
                            || "FAILED".equals(newStatus);

            case "STARTING" ->
                    "RUNNING".equals(newStatus)
                            || "FAILED".equals(newStatus);

            case "RUNNING" ->
                    "STOPPING".equals(newStatus)
                            || "EXPIRED".equals(newStatus)
                            || "FAILED".equals(newStatus);

            case "STOPPING" ->
                    "STOPPED".equals(newStatus)
                            || "FAILED".equals(newStatus);

            case "STOPPED" ->
                    "STARTING".equals(newStatus)
                            || "EXPIRED".equals(newStatus);

            case "FAILED" ->
                    "STARTING".equals(newStatus)
                            || "EXPIRED".equals(newStatus);

            default -> false;
        };
    }
}
