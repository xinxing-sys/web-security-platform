
package com.websecurity.platform.service;

import com.websecurity.platform.entity.LabDeployConfig;

public interface LabDeployConfigService {

    LabDeployConfig getByLabConfigId(Long labConfigId);

    void saveOrUpdate(LabDeployConfig config);
}
