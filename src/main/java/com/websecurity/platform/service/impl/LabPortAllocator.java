
package com.websecurity.platform.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.websecurity.platform.entity.LabSession;
import com.websecurity.platform.mapper.LabSessionMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class LabPortAllocator {

    private final LabSessionMapper labSessionMapper;
    private final DockerComposeManager dockerComposeManager;

    @Value("${app.docker.port-start:4292}")
    private int portStart;

    @Value("${app.docker.port-end:4399}")
    private int portEnd;

    public LabPortAllocator(
            LabSessionMapper labSessionMapper,
            DockerComposeManager dockerComposeManager) {

        this.labSessionMapper = labSessionMapper;
        this.dockerComposeManager = dockerComposeManager;
    }

    /**
     * 数据库唯一索引会限制所有记录的端口值，因此只排除当前实例记录。
     */
    private boolean isReservedByOtherSession(
            int port,
            Long sessionId) {

        LambdaQueryWrapper<LabSession> query =
                new LambdaQueryWrapper<LabSession>()
                        .eq(LabSession::getHostPort, port);

        if (sessionId != null) {
            query.ne(LabSession::getId, sessionId);
        }

        Long count = labSessionMapper.selectCount(query);

        return count != null && count > 0;
    }

    /**
     * 判断指定任务能否继续使用自己的原端口。
     */
    public boolean canReusePort(
            int port,
            Long sessionId) {

        if (port < portStart || port > portEnd) {
            return false;
        }

        if (!dockerComposeManager.isPortAvailable(port)) {
            return false;
        }

        return !isReservedByOtherSession(port, sessionId);
    }

    /**
     * 为指定任务分配一个新端口。
     */
    public synchronized int allocate(
            Long taskId,
            Long sessionId) {

        if (taskId == null || taskId <= 0) {
            throw new IllegalArgumentException(
                    "实验任务ID不合法"
            );
        }

        if (portStart < 1024
                || portEnd > 65535
                || portStart > portEnd) {

            throw new IllegalStateException(
                    "Docker端口范围配置不正确"
            );
        }

        for (int port = portStart; port <= portEnd; port++) {

            // 检查操作系统端口是否可用
            if (!dockerComposeManager.isPortAvailable(port)) {
                continue;
            }

            // 数据库唯一索引不区分任务或状态，按记录ID排除当前实例。
            if (isReservedByOtherSession(port, sessionId)) {
                continue;
            }

            return port;
        }

        throw new IllegalStateException(
                "没有可分配的DVWA端口，请检查端口范围"
        );
    }
}
