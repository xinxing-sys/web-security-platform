
package com.websecurity.platform.controller;

import com.websecurity.platform.entity.SysUser;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class AdminLabPageController {

    /**
     * 现有 DVWA 靶场实例管理页面
     */
    @GetMapping("/admin/labs")
    public String adminLabs(HttpServletRequest request) {

        if (!isAdmin(request)) {
            return "redirect:/login";
        }

        return "admin-labs";
    }

    /**
     * 通用 Web 靶场配置管理页面
     */
    @GetMapping("/admin/generic-labs")
    public String genericLabs(HttpServletRequest request) {

        if (!isAdmin(request)) {
            return "redirect:/login";
        }

        return "admin-generic-labs";
    }

    /**
     * 检查当前会话是否为有效管理员会话
     */
    private boolean isAdmin(HttpServletRequest request) {

        HttpSession session = request.getSession(false);

        if (session == null) {
            return false;
        }

        Object loginUser = session.getAttribute("loginUser");

        if (!(loginUser instanceof SysUser)) {
            return false;
        }

        SysUser user = (SysUser) loginUser;

        return user.getId() != null
                && "ADMIN".equals(user.getRole());
    }
}
