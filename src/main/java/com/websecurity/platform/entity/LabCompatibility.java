
package com.websecurity.platform.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/**
 * 靶场兼容性检测记录实体类
 */
@TableName("lab_compatibility")
public class LabCompatibility {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    @TableField("lab_config_id")
    private Long labConfigId;

    @TableField("check_type")
    private String checkType;

    @TableField("check_status")
    private String checkStatus;

    // MySQL JSON 字段
    @TableField("check_result")
    private String checkResult;

    @TableField("error_message")
    private String errorMessage;

    @TableField("checked_at")
    private LocalDateTime checkedAt;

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

    public String getCheckType() {
        return checkType;
    }

    public void setCheckType(String checkType) {
        this.checkType = checkType;
    }

    public String getCheckStatus() {
        return checkStatus;
    }

    public void setCheckStatus(String checkStatus) {
        this.checkStatus = checkStatus;
    }

    public String getCheckResult() {
        return checkResult;
    }

    public void setCheckResult(String checkResult) {
        this.checkResult = checkResult;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public void setErrorMessage(String errorMessage) {
        this.errorMessage = errorMessage;
    }

    public LocalDateTime getCheckedAt() {
        return checkedAt;
    }

    public void setCheckedAt(LocalDateTime checkedAt) {
        this.checkedAt = checkedAt;
    }
}
