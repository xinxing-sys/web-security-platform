
package com.websecurity.platform.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/**
 * 靶场代理配置实体类
 */
@TableName("lab_proxy_config")
public class LabProxyConfig {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    @TableField("lab_config_id")
    private Long labConfigId;

    @TableField("proxy_enabled")
    private Boolean proxyEnabled;

    @TableField("base_path")
    private String basePath;

    @TableField("upstream_path")
    private String upstreamPath;

    // 以下字段对应 MySQL JSON
    @TableField("cookie_config")
    private String cookieConfig;

    @TableField("header_config")
    private String headerConfig;

    @TableField("rewrite_config")
    private String rewriteConfig;

    @TableField("adapter_type")
    private String adapterType;

    @TableField("custom_config")
    private String customConfig;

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

    public Boolean getProxyEnabled() {
        return proxyEnabled;
    }

    public void setProxyEnabled(Boolean proxyEnabled) {
        this.proxyEnabled = proxyEnabled;
    }

    public String getBasePath() {
        return basePath;
    }

    public void setBasePath(String basePath) {
        this.basePath = basePath;
    }

    public String getUpstreamPath() {
        return upstreamPath;
    }

    public void setUpstreamPath(String upstreamPath) {
        this.upstreamPath = upstreamPath;
    }

    public String getCookieConfig() {
        return cookieConfig;
    }

    public void setCookieConfig(String cookieConfig) {
        this.cookieConfig = cookieConfig;
    }

    public String getHeaderConfig() {
        return headerConfig;
    }

    public void setHeaderConfig(String headerConfig) {
        this.headerConfig = headerConfig;
    }

    public String getRewriteConfig() {
        return rewriteConfig;
    }

    public void setRewriteConfig(String rewriteConfig) {
        this.rewriteConfig = rewriteConfig;
    }

    public String getAdapterType() {
        return adapterType;
    }

    public void setAdapterType(String adapterType) {
        this.adapterType = adapterType;
    }

    public String getCustomConfig() {
        return customConfig;
    }

    public void setCustomConfig(String customConfig) {
        this.customConfig = customConfig;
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
