package com.websecurity.platform.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.websecurity.platform.entity.LabSession;
import com.websecurity.platform.mapper.LabSessionMapper;
import com.websecurity.platform.service.LabRenewalService;
import com.websecurity.platform.service.LabSessionService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

@Service
public class LabRenewalServiceImpl implements LabRenewalService {

    private static final String STATUS_RUNNING = "RUNNING";

    private static final int RENEW_MINUTES = 60;

    private static final int MAX_LIFETIME_HOURS = 4;

    private final LabSessionMapper labSessionMapper;

    private final LabSessionService labSessionService;

    public LabRenewalServiceImpl(
            LabSessionMapper labSessionMapper,
            LabSessionService labSessionService) {

        this.labSessionMapper = labSessionMapper;
        this.labSessionService = labSessionService;
    }

    /**
     * 续期当前学生自己的靶场实例。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public LabSession renew(Long userId, Long taskId) {

        // 1. 验证任务归属、任务状态及实验类型
        labSessionService.validateTaskForLab(userId, taskId);

        // 2. 查询当前学生自己的靶场实例
        LabSession current = labSessionMapper.selectOne(
                new LambdaQueryWrapper<LabSession>()
                        .eq(LabSession::getUserId, userId)
                        .eq(LabSession::getTaskId, taskId)
                        .last("LIMIT 1")
        );

        if (current == null) {
            throw new IllegalArgumentException(
                    "当前任务尚未创建靶场实例"
            );
        }

        // 3. 必须处于运行状态
        if (!STATUS_RUNNING.equals(current.getStatus())) {
            throw new IllegalArgumentException(
                    "只有运行中的靶场实例才能续期"
            );
        }

        // 4. 检查生命周期字段
        if (current.getStartedAt() == null
                || current.getExpiresAt() == null) {

            throw new IllegalStateException(
                    "当前靶场实例缺少有效期信息，无法续期"
            );
        }

        LocalDateTime now = LocalDateTime.now();

        // 5. 已经到期不能续期
        if (!current.getExpiresAt().isAfter(now)) {
            throw new IllegalArgumentException(
                    "靶场实例已经到期，无法续期，请重新启动实验"
            );
        }

        // 6. 计算允许的最晚到期时间
        LocalDateTime maximumExpiry =
                current.getStartedAt().plusHours(MAX_LIFETIME_HOURS);

        // 7. 已经达到最长有效时间
        if (!current.getExpiresAt().isBefore(maximumExpiry)) {
            throw new IllegalArgumentException(
                    "靶场实例已达到4小时最长使用时间，无法继续续期"
            );
        }

        // 8. 使用数据库原子更新，避免并发续期突破4小时上限
        LambdaUpdateWrapper<LabSession> updateWrapper =
                new LambdaUpdateWrapper<>();

        updateWrapper
                .eq(LabSession::getId, current.getId())
                .eq(LabSession::getUserId, userId)
                .eq(LabSession::getTaskId, taskId)
                .eq(LabSession::getStatus, STATUS_RUNNING)
                .gt(LabSession::getExpiresAt, now)
                .lt(LabSession::getExpiresAt, maximumExpiry)
                .setSql(
                        "expires_at = LEAST(" +
                                "DATE_ADD(expires_at, INTERVAL 1 HOUR), " +
                                "DATE_ADD(started_at, INTERVAL 4 HOUR)" +
                                ")"
                );

        int updated = labSessionMapper.update(
                null,
                updateWrapper
        );

        if (updated != 1) {
            throw new IllegalStateException(
                    "续期失败，靶场状态可能已经变化，请刷新页面后重试"
            );
        }

        // 9. 查询更新后的实例
        LabSession renewed = labSessionMapper.selectById(
                current.getId()
        );

        if (renewed == null) {
            throw new IllegalStateException(
                    "续期完成后未能查询到靶场实例"
            );
        }

        return renewed;
    }
}