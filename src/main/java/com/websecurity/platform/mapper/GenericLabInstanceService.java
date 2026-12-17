
package com.websecurity.platform.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.websecurity.platform.entity.LabInstance;

public interface GenericLabInstanceService {

    IPage<LabInstance> query(
            Integer pageNum,
            Integer pageSize,
            Long labConfigId,
            String status
    );

    LabInstance getById(Long id);

    LabInstance createPending(Long labConfigId);

    void updateStatus(
            Long id,
            String status,
            String errorMessage
    );
}
