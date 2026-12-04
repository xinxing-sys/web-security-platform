
package com.websecurity.platform.controller;

import com.websecurity.platform.entity.LabSession;
import com.websecurity.platform.entity.SysUser;
import com.websecurity.platform.service.LabSessionService;
import com.websecurity.platform.service.impl.DvwaSessionManager;
import com.websecurity.platform.service.impl.DvwaSessionManager.DvwaSession;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.LocalDateTime;
import java.util.Enumeration;
import java.util.Set;

@RestController
@RequestMapping("/student/lab")
public class DvwaProxyController {

    private static final Set<String> ALLOWED_METHODS = Set.of(
            "GET", "POST", "HEAD"
    );

    private static final Set<String> FORWARDED_REQUEST_HEADERS = Set.of(
            "accept",
            "accept-language",
            "content-type",
            "user-agent",
            "referer",
            "origin"
    );

    private final LabSessionService labSessionService;
    private final DvwaSessionManager dvwaSessionManager;

    public DvwaProxyController(
            LabSessionService labSessionService,
            DvwaSessionManager dvwaSessionManager) {
        this.labSessionService = labSessionService;
        this.dvwaSessionManager = dvwaSessionManager;
    }

    @RequestMapping("/{taskId}")
    public ResponseEntity<byte[]> proxyRoot(
            @PathVariable Long taskId,
            HttpServletRequest request,
            HttpSession httpSession) {
        return proxy(taskId, "", request, httpSession);
    }

    @RequestMapping("/{taskId}/**")
    public ResponseEntity<byte[]> proxyPath(
            @PathVariable Long taskId,
            HttpServletRequest request,
            HttpSession httpSession) {

        String requestUri = request.getRequestURI();
        String prefix = request.getContextPath()
                + "/student/lab/" + taskId;

        String relativePath = requestUri.substring(
                Math.min(prefix.length(), requestUri.length())
        );

        while (relativePath.startsWith("/")) {
            relativePath = relativePath.substring(1);
        }

        return proxy(taskId, relativePath, request, httpSession);
    }

    private ResponseEntity<byte[]> proxy(
            Long taskId,
            String relativePath,
            HttpServletRequest request,
            HttpSession httpSession) {

        try {
            SysUser user = getStudent(httpSession);

            LabSession labSession =
                    labSessionService.getMySession(user.getId(), taskId);

            validateLabSession(labSession);

            DvwaSession dvwaSession =
                    dvwaSessionManager.getSession(taskId);

            if (dvwaSession == null) {
                return textResponse(
                        HttpStatus.SERVICE_UNAVAILABLE,
                        "靶场登录会话不存在，请返回实验详情页重新启动靶场。"
                );
            }

            int port = dvwaSession.getPort();

            if (labSession.getHostPort() == null
                    || labSession.getHostPort() != port) {
                return textResponse(
                        HttpStatus.FORBIDDEN,
                        "靶场实例与登录会话不匹配。"
                );
            }

            String method = request.getMethod().toUpperCase();

            if (!ALLOWED_METHODS.contains(method)) {
                return textResponse(
                        HttpStatus.METHOD_NOT_ALLOWED,
                        "不支持的请求方法。"
                );
            }

            String normalizedPath = normalizePath(relativePath);

            if (!isAllowedPath(normalizedPath)) {
                return textResponse(
                        HttpStatus.FORBIDDEN,
                        "当前路径不允许通过实验代理访问。"
                );
            }

            String query = request.getQueryString();

            String target = dvwaSession.getBaseUrl()
                    + "/" + normalizedPath;

            if (query != null && !query.isBlank()) {
                target += "?" + query;
            }

            HttpRequest.Builder builder =
                    HttpRequest.newBuilder()
                            .uri(URI.create(target))
                            .timeout(java.time.Duration.ofSeconds(60));

            Enumeration<String> headerNames =
                    request.getHeaderNames();

            while (headerNames.hasMoreElements()) {
                String name = headerNames.nextElement();
                String lowerName = name.toLowerCase();

                if (FORWARDED_REQUEST_HEADERS.contains(lowerName)) {
                    builder.header(name, request.getHeader(name));
                }
            }

            if ("GET".equals(method)) {
                builder.GET();
            } else if ("HEAD".equals(method)) {
                builder.method(
                        "HEAD",
                        HttpRequest.BodyPublishers.noBody()
                );
            } else {
                byte[] body = request.getInputStream().readAllBytes();

                builder.method(
                        "POST",
                        HttpRequest.BodyPublishers.ofByteArray(body)
                );
            }

            HttpResponse<byte[]> upstream =
                    dvwaSession.getClient().send(
                            builder.build(),
                            HttpResponse.BodyHandlers.ofByteArray()
                    );

            HttpHeaders responseHeaders = new HttpHeaders();

            upstream.headers().map().forEach((name, values) -> {
                String lower = name.toLowerCase();

                if (!Set.of(
                        "transfer-encoding",
                        "connection",
                        "content-length",
                        "set-cookie",
                        "location"
                ).contains(lower)) {
                    responseHeaders.put(name, values);
                }
            });

            String location = upstream.headers()
                    .firstValue("location")
                    .orElse(null);

            if (location != null) {
                responseHeaders.set(
                        HttpHeaders.LOCATION,
                        rewriteLocation(location, dvwaSession, taskId)
                );
            }

            byte[] responseBody = upstream.body();

            String contentType = upstream.headers()
                    .firstValue("content-type")
                    .orElse("");

            if (contentType.contains("text/html")) {
                String html = new String(
                        responseBody,
                        java.nio.charset.StandardCharsets.UTF_8
                );

                html = rewriteHtml(html, taskId);

                responseBody = html.getBytes(
                        java.nio.charset.StandardCharsets.UTF_8
                );
            }

            return ResponseEntity
                    .status(upstream.statusCode())
                    .headers(responseHeaders)
                    .body(responseBody);

        } catch (IllegalArgumentException e) {
            return textResponse(HttpStatus.FORBIDDEN, e.getMessage());

        } catch (IOException e) {
            return textResponse(
                    HttpStatus.BAD_GATEWAY,
                    "连接DVWA靶场失败：" + e.getMessage()
            );

        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();

            return textResponse(
                    HttpStatus.INTERNAL_SERVER_ERROR,
                    "靶场代理请求被中断。"
            );
        }
    }

    private SysUser getStudent(HttpSession session) {
        Object value = session.getAttribute("loginUser");

        if (!(value instanceof SysUser)) {
            throw new IllegalArgumentException("请先登录平台。");
        }

        SysUser user = (SysUser) value;

        if (!"STUDENT".equals(user.getRole())) {
            throw new IllegalArgumentException("只有学生可以访问实验靶场。");
        }

        if (user.getId() == null) {
            throw new IllegalArgumentException("用户身份无效。");
        }

        return user;
    }

    private void validateLabSession(LabSession session) {
        if (session == null) {
            throw new IllegalArgumentException("当前学生没有该实验靶场。");
        }

        if (!"RUNNING".equals(session.getStatus())) {
            throw new IllegalArgumentException("靶场当前未运行。");
        }

        if (session.getExpiresAt() == null
                || !session.getExpiresAt().isAfter(LocalDateTime.now())) {
            throw new IllegalArgumentException("靶场已到期，请重新启动实验。");
        }

        if (session.getHostPort() == null
                || session.getHostPort() < 4292
                || session.getHostPort() > 4399) {
            throw new IllegalArgumentException("靶场端口无效。");
        }
    }

    private String normalizePath(String path) {
        String value = path == null ? "" : path;

        if (value.contains("\\")
                || value.contains("..")
                || value.startsWith("//")
                || value.contains("%2e")
                || value.contains("%2E")) {
            throw new IllegalArgumentException("请求路径不合法。");
        }

        return value;
    }

    /**
     * 第一阶段临时路径规则。
     * 后续第三步会替换为按实验类型配置的严格模块白名单。
     */
    private boolean isAllowedPath(String path) {
        if (path.isBlank()) {
            return true;
        }

        if (path.equals("login.php")
                || path.equals("setup.php")
                || path.startsWith("config/")
                || path.startsWith("database/")) {
            return false;
        }

        return path.startsWith("vulnerabilities/")
                || path.startsWith("dvwa/")
                || path.startsWith("favicon")
                || path.equals("index.php");
    }

    private String rewriteLocation(
            String location,
            DvwaSession session,
            Long taskId) {

        String base = session.getBaseUrl();

        if (location.startsWith(base)) {
            return location.substring(base.length())
                    .replaceFirst("^/", "/student/lab/" + taskId + "/");
        }

        if (location.startsWith("/")) {
            return "/student/lab/" + taskId + location;
        }

        return location;
    }

    private String rewriteHtml(String html, Long taskId) {
        String prefix = "/student/lab/" + taskId + "/";

        html = html.replace(
                "href=\"/",
                "href=\"" + prefix
        );

        html = html.replace(
                "src=\"/",
                "src=\"" + prefix
        );

        html = html.replace(
                "action=\"/",
                "action=\"" + prefix
        );

        html = html.replace(
                "href='/",
                "href='" + prefix
        );

        html = html.replace(
                "src='/",
                "src='" + prefix
        );

        html = html.replace(
                "action='/",
                "action='" + prefix
        );

        return html;
    }

    private ResponseEntity<byte[]> textResponse(
            HttpStatus status,
            String message) {

        return ResponseEntity.status(status)
                .contentType(MediaType.TEXT_PLAIN)
                .body(message.getBytes(
                        java.nio.charset.StandardCharsets.UTF_8
                ));
    }
}
