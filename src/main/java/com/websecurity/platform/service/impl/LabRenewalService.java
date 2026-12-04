package com.websecurity.platform.service;

import com.websecurity.platform.entity.LabSession;

public interface LabRenewalService {

    /**
     * 为当前学生的靶场实例续期。
     *
     * 每次增加1小时，总时长不超过首次启动后的4小时。
     */
    LabSession renew(Long userId, Long taskId);
}