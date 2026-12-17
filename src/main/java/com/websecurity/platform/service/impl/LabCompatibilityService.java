
package com.websecurity.platform.service;

import com.websecurity.platform.entity.LabCompatibility;

import java.util.List;

public interface LabCompatibilityService {

    List<LabCompatibility> listByLabConfigId(Long labConfigId);

    void record(LabCompatibility compatibility);
}
