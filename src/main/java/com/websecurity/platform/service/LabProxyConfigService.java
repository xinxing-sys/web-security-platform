
package com.websecurity.platform.service;

import com.websecurity.platform.entity.LabProxyConfig;

public interface LabProxyConfigService {

    LabProxyConfig getByLabConfigId(Long labConfigId);

    void saveOrUpdate(LabProxyConfig config);
}
