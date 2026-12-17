
package com.websecurity.platform.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.websecurity.platform.entity.LabConfig;

public interface LabConfigService {

    IPage<LabConfig> query(
            Integer pageNum,
            Integer pageSize,
            String keyword,
            String labType,
            String status
    );

    LabConfig getById(Long id);

    void add(LabConfig config, Long adminId);

    void update(LabConfig config);

    void delete(Long id);

    void enableUrlConfig(Long id);
}
