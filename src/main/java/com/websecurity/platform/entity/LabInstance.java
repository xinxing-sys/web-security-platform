
package com.websecurity.platform.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/**
 * 通用靶场运行实例实体类
 */
@TableName("lab_instance")
public class LabInstance {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    @TableField("lab_config_id")
    private Long labConfigId;

    @TableField("instance_key")
    private String instanceKey;

    @TableField("deploy_project_name")
    private String deployProjectName;

    // MySQL JSON 字段
    @TableField("service_info")
    private String serviceInfo;

    // MySQL JSON 字段
    @TableField("container_info")
    private String containerInfo;

    @TableField("access_url")
    private String accessUrl;

    private String status;

    @TableField("started_at")
    private LocalDateTime startedAt;

    @TableField("expires_at")
    private LocalDateTime expiresAt;

    @TableField("stopped_at")
    private LocalDateTime stoppedAt;

    @TableField("last_error")
    private String lastError;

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

    public String getInstanceKey() {
        return instanceKey;
    }

    public void setInstanceKey(String instanceKey) {
        this.instanceKey = instanceKey;
    }

    public String getDeployProjectName() {
        return deployProjectName;
    }

    public void setDeployProjectName(String deployProjectName) {
        this.deployProjectName = deployProjectName;
    }

    public String getServiceInfo() {
        return serviceInfo;
    }

    public void setServiceInfo(String serviceInfo) {
        this.serviceInfo = serviceInfo;
    }

    public String getContainerInfo() {
        return containerInfo;
    }

    public void setContainerInfo(String containerInfo) {
        this.containerInfo = containerInfo;
    }

    public String getAccessUrl() {
        return accessUrl;
    }

    public void setAccessUrl(String accessUrl) {
        this.accessUrl = accessUrl;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public LocalDateTime getStartedAt() {
        return startedAt;
    }

    public void setStartedAt(LocalDateTime startedAt) {
        this.startedAt = startedAt;
    }

    public LocalDateTime getExpiresAt() {
        return expiresAt;
    }

    public void setExpiresAt(LocalDateTime expiresAt) {
        this.expiresAt = expiresAt;
    }

    public LocalDateTime getStoppedAt() {
        return stoppedAt;
    }

    public void setStoppedAt(LocalDateTime stoppedAt) {
        this.stoppedAt = stoppedAt;
    }

    public String getLastError() {
        return lastError;
    }

    public void setLastError(String lastError) {
        this.lastError = lastError;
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
