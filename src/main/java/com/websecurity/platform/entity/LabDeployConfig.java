
package com.websecurity.platform.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/**
 * Docker 靶场部署配置实体类
 */
@TableName("lab_deploy_config")
public class LabDeployConfig {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    @TableField("lab_config_id")
    private Long labConfigId;

    @TableField("deploy_type")
    private String deployType;

    // MySQL JSON 字段
    @TableField("image_config")
    private String imageConfig;

    @TableField("compose_content")
    private String composeContent;

    @TableField("compose_version")
    private String composeVersion;

    @TableField("project_name")
    private String projectName;

    @TableField("config_status")
    private String configStatus;

    // MySQL JSON 字段
    @TableField("security_check_result")
    private String securityCheckResult;

    @TableField("created_at")
    private LocalDateTime createdAt;

    @TableField("updated_at")
    private LocalDateTime updatedAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getLabConfigId() {
        return labConfigId;
    }

    public void setLabConfigId(Long labConfigId) {
        this.labConfigId = labConfigId;
    }

    public String getDeployType() {
        return deployType;
    }

    public void setDeployType(String deployType) {
        this.deployType = deployType;
    }

    public String getImageConfig() {
        return imageConfig;
    }

    public void setImageConfig(String imageConfig) {
        this.imageConfig = imageConfig;
    }

    public String getComposeContent() {
        return composeContent;
    }

    public void setComposeContent(String composeContent) {
        this.composeContent = composeContent;
    }

    public String getComposeVersion() {
        return composeVersion;
    }

    public void setComposeVersion(String composeVersion) {
        this.composeVersion = composeVersion;
    }

    public String getProjectName() {
        return projectName;
    }

    public void setProjectName(String projectName) {
        this.projectName = projectName;
    }

    public String getConfigStatus() {
        return configStatus;
    }

    public void setConfigStatus(String configStatus) {
        this.configStatus = configStatus;
    }

    public String getSecurityCheckResult() {
        return securityCheckResult;
    }

    public void setSecurityCheckResult(String securityCheckResult) {
        this.securityCheckResult = securityCheckResult;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(LocalDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }
}
