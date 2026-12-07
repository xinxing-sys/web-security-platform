
package com.websecurity.platform.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.websecurity.platform.entity.Experiment;
import com.websecurity.platform.entity.ExperimentTask;
import com.websecurity.platform.entity.LabSession;
import com.websecurity.platform.entity.SysUser;
import com.websecurity.platform.mapper.ExperimentMapper;
import com.websecurity.platform.mapper.ExperimentTaskMapper;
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
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Enumeration;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@RestController
@RequestMapping("/student/lab")
public class DvwaProxyController {

    private static final int MIN_PORT = 4292;
    private static final int MAX_PORT = 4399;

    private static final Set<String> ALLOWED_METHODS =
            Set.of("GET", "POST", "HEAD");

    private static final Set<String> FORWARDED_REQUEST_HEADERS =
            Set.of(
                    "accept",
                    "accept-language",
                    "content-type",
                    "user-agent"
            );

    private static final Set<String> BLOCKED_PATHS =
            Set.of(
                    "login.php",
                    "setup.php",
                    "security.php",
                    "phpinfo.php"
            );

    private static final Pattern HTML_URL_PATTERN =
            Pattern.compile(
                    "(?i)(href|src|action|data-src)\\s*=\\s*(['\"])(.*?)\\2"
            );

    private static final Pattern CSS_URL_PATTERN =
            Pattern.compile(
                    "(?i)url\\(\\s*(['\"]?)(.*?)\\1\\s*\\)"
            );

    /**
     * 匹配 DVWA 左侧导航菜单区域。
     *
     * 只匹配 main_menu 和 main_menu_padded，
     * 不影响 main_body 中的实验内容。
     */
    private static final Pattern NAV_MENU_PATTERN =
            Pattern.compile(
                    "(?is)(<div\\s+id\\s*=\\s*[\"']main_menu[\"']\\s*>\\s*"
                            + "<div\\s+id\\s*=\\s*[\"']main_menu_padded[\"']\\s*>).*?"
                            + "(</div>\\s*</div>)"
            );


    private final LabSessionService labSessionService;
    private final DvwaSessionManager dvwaSessionManager;
    private final ExperimentTaskMapper taskMapper;
    private final ExperimentMapper experimentMapper;

    public DvwaProxyController(
            LabSessionService labSessionService,
            DvwaSessionManager dvwaSessionManager,
            ExperimentTaskMapper taskMapper,
            ExperimentMapper experimentMapper) {

        this.labSessionService = labSessionService;
        this.dvwaSessionManager = dvwaSessionManager;
        this.taskMapper = taskMapper;
        this.experimentMapper = experimentMapper;
    }

    @RequestMapping("/{taskId}")
    public ResponseEntity<byte[]> proxyRoot(
            @PathVariable Long taskId,
            HttpServletRequest request,
            HttpSession httpSession) {

        return proxy(
                taskId,
                "",
                request,
                httpSession
        );
    }

    @RequestMapping("/{taskId}/**")
    public ResponseEntity<byte[]> proxyPath(
            @PathVariable Long taskId,
            HttpServletRequest request,
            HttpSession httpSession) {

        String requestUri = request.getRequestURI();

        String prefix = request.getContextPath()
                + "/student/lab/" + taskId;

        if (!requestUri.startsWith(prefix)) {
            return textResponse(
                    HttpStatus.BAD_REQUEST,
                    "请求路径不正确。"
            );
        }

        String relativePath = requestUri.substring(
                prefix.length()
        );

        while (relativePath.startsWith("/")) {
            relativePath = relativePath.substring(1);
        }

        return proxy(
                taskId,
                relativePath,
                request,
                httpSession
        );
    }

    private ResponseEntity<byte[]> proxy(
            Long taskId,
            String relativePath,
            HttpServletRequest request,
            HttpSession httpSession) {

        try {
            SysUser user = getStudent(httpSession);

            LabSession labSession =
                    labSessionService.getMySession(
                            user.getId(),
                            taskId
                    );

            validateLabSession(labSession);

            Experiment experiment = validateExperimentForProxy(
                    user.getId(),
                    taskId
            );

            DvwaSession dvwaSession =
                    dvwaSessionManager.getSession(taskId);

            if (dvwaSession == null) {
                return textResponse(
                        HttpStatus.SERVICE_UNAVAILABLE,
                        "DVWA登录会话不存在，请返回实验详情页重新启动靶场。"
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

            String method = request.getMethod()
                    .toUpperCase(Locale.ROOT);

            if (!ALLOWED_METHODS.contains(method)) {
                return textResponse(
                        HttpStatus.METHOD_NOT_ALLOWED,
                        "不支持的请求方法。"
                );
            }

            String normalizedPath =
                    normalizePath(relativePath);

            if (normalizedPath.isBlank()) {
                return ResponseEntity.status(HttpStatus.FOUND)
                        .header(
                                HttpHeaders.LOCATION,
                                "/student/lab/" + taskId
                                        + "/" + experiment.getLessonCode()
                        )
                        .build();
            }

            if (!isAllowedPath(normalizedPath,experiment.getLessonCode())) {
                return textResponse(
                        HttpStatus.FORBIDDEN,
                        "当前实验不允许访问该DVWA路径。"
                );
            }

            String target = dvwaSession.getBaseUrl()
                    + "/" + normalizedPath;

            String query = request.getQueryString();

            if (query != null && !query.isBlank()) {
                target += "?" + query;
            }

            HttpRequest.Builder builder =
                    HttpRequest.newBuilder()
                            .uri(URI.create(target))
                            .timeout(Duration.ofSeconds(60));

            Enumeration<String> headerNames =
                    request.getHeaderNames();

            while (headerNames.hasMoreElements()) {
                String name = headerNames.nextElement();

                if (FORWARDED_REQUEST_HEADERS.contains(
                        name.toLowerCase(Locale.ROOT))) {

                    builder.header(
                            name,
                            request.getHeader(name)
                    );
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
                byte[] body =
                        request.getInputStream().readAllBytes();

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

            HttpHeaders responseHeaders =
                    new HttpHeaders();

            Map<String, java.util.List<String>> headers =
                    upstream.headers().map();

            headers.forEach((name, values) -> {
                String lower = name.toLowerCase(Locale.ROOT);

                if (!Set.of(
                        "transfer-encoding",
                        "connection",
                        "content-length",
                        "content-encoding",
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
                        rewriteLocation(
                                location,
                                dvwaSession,
                                taskId
                        )
                );
            }

            byte[] responseBody = upstream.body();

            String contentType = upstream.headers()
                    .firstValue("content-type")
                    .orElse("");

            if (contentType.toLowerCase(Locale.ROOT)
                    .contains("text/html")) {

                String html = new String(
                        responseBody,
                        StandardCharsets.UTF_8
                );

// 第一步：改写 DVWA 原始 HTML 中的资源路径
                html = rewriteHtml(html, taskId);

// 第二步：精简左侧导航，只保留三个 XSS 实验
                html = filterExperimentNavigation(
                        html,
                        taskId,
                        normalizedPath,
                        experiment
                );
                // 第三步：统一注入实验页面样式
                html = enhanceDvwaHtml(html);

                responseBody = html.getBytes(
                        StandardCharsets.UTF_8
                );

                responseHeaders.remove(
                        HttpHeaders.CONTENT_LENGTH
                );
            }

            if (contentType.toLowerCase(Locale.ROOT)
                    .contains("text/css")) {

                String css = new String(
                        responseBody,
                        StandardCharsets.UTF_8
                );

                // 第一步：重写 DVWA 原始 CSS 资源路径
                css = rewriteCss(css, taskId);

                // 第二步：只对 DVWA 主样式表进行页面美化


                responseBody = css.getBytes(
                        StandardCharsets.UTF_8
                );

                responseHeaders.remove(
                        HttpHeaders.CONTENT_LENGTH
                );
            }

            return ResponseEntity
                    .status(upstream.statusCode())
                    .headers(responseHeaders)
                    .body(responseBody);

        } catch (IllegalArgumentException e) {

            return textResponse(
                    HttpStatus.FORBIDDEN,
                    e.getMessage()
            );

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
            throw new IllegalArgumentException(
                    "请先登录平台。"
            );
        }

        SysUser user = (SysUser) value;

        if (!"STUDENT".equals(user.getRole())) {
            throw new IllegalArgumentException(
                    "只有学生可以访问实验靶场。"
            );
        }

        if (user.getId() == null) {
            throw new IllegalArgumentException(
                    "用户身份无效。"
            );
        }

        return user;
    }

    private void validateLabSession(LabSession session) {

        if (session == null) {
            throw new IllegalArgumentException(
                    "当前学生没有该实验靶场。"
            );
        }

        if (!"RUNNING".equals(session.getStatus())) {
            throw new IllegalArgumentException(
                    "靶场当前未运行。"
            );
        }

        if (session.getExpiresAt() == null
                || !session.getExpiresAt()
                .isAfter(LocalDateTime.now())) {

            throw new IllegalArgumentException(
                    "靶场已到期，请重新启动实验。"
            );
        }

        if (session.getHostPort() == null
                || session.getHostPort() < MIN_PORT
                || session.getHostPort() > MAX_PORT) {

            throw new IllegalArgumentException(
                    "靶场端口无效。"
            );
        }
    }

    /**
     * 根据当前学生的任务查询实验资源。
     * 只有名称或lessonCode标识为XSS的实验才允许使用此代理。
     */

    /**
     * 校验当前学生任务对应的 DVWA 实验。
     *
     * 不再根据实验名称判断是否为 XSS，
     * 而是根据实验配置中的 platformType 和 lessonCode 判断。
     */
    private Experiment validateExperimentForProxy(
            Long userId,
            Long taskId) {

        ExperimentTask task = taskMapper.selectOne(
                new LambdaQueryWrapper<ExperimentTask>()
                        .eq(ExperimentTask::getId, taskId)
                        .eq(ExperimentTask::getUserId, userId)
        );

        if (task == null) {
            throw new IllegalArgumentException(
                    "实验任务不存在或无权访问。"
            );
        }

        Experiment experiment = experimentMapper.selectById(
                task.getExperimentId()
        );

        if (experiment == null) {
            throw new IllegalArgumentException(
                    "关联的实验资源不存在。"
            );
        }

        if (experiment.getStatus() == null
                || experiment.getStatus() != 1) {
            throw new IllegalArgumentException(
                    "当前实验已停用，不能访问靶场。"
            );
        }

        if (!"DVWA".equalsIgnoreCase(
                experiment.getPlatformType() == null
                        ? ""
                        : experiment.getPlatformType().trim())) {

            throw new IllegalArgumentException(
                    "当前实验尚未配置为 DVWA 靶场。"
            );
        }

        // 必须配置一个明确的 DVWA 漏洞目录
        normalizeLessonCode(experiment.getLessonCode());

        return experiment;
    }

    /**
     * 校验并规范化 DVWA 实验路径。
     *
     * 仅允许 vulnerabilities 下的一级漏洞目录，
     * 例如 vulnerabilities/sqli/、vulnerabilities/xss_r/。
     */
    private String normalizeLessonCode(String lessonCode) {

        if (lessonCode == null || lessonCode.isBlank()) {
            throw new IllegalArgumentException(
                    "当前实验尚未配置 DVWA 实验路径，请联系管理员。"
            );
        }

        String value = lessonCode.trim().toLowerCase(Locale.ROOT);

        while (value.startsWith("/")) {
            value = value.substring(1);
        }

        if (!value.endsWith("/")) {
            value += "/";
        }

        if (!value.matches(
                "^vulnerabilities/[a-z0-9_-]+/$"
        )) {
            throw new IllegalArgumentException(
                    "DVWA 实验路径格式不正确，应填写 vulnerabilities/漏洞目录/。"
            );
        }

        return value;
    }


    private String normalizePath(String path) {

        String value = path == null ? "" : path.trim();

        String lower = value.toLowerCase(Locale.ROOT);

        if (value.contains("\\")
                || value.contains("..")
                || value.startsWith("//")
                || lower.contains("%2e")
                || lower.contains("%2f")
                || lower.contains("%5c")
                || value.contains("\0")) {

            throw new IllegalArgumentException(
                    "请求路径不合法。"
            );
        }

        while (value.startsWith("/")) {
            value = value.substring(1);
        }

        return value;
    }

    /**
     * XSS实验白名单：
     * 1. 反射型XSS
     * 2. 存储型XSS
     * 3. DOM型XSS
     * 4. DVWA必要公共静态资源
     */
    /**
     * DVWA 通用实验路径白名单。
     *
     * 漏洞页面：
     * 只允许当前实验 lessonCode 对应的目录及其子路径。
     *
     * 公共资源：
     * 允许 DVWA 页面运行所需的 CSS、JS、图片和 favicon。
     *
     * 不允许学生通过代理访问其他漏洞目录。
     */
    private boolean isAllowedPath(
            String path,
            String lessonCode) {

        if (path == null || path.isBlank()) {
            return false;
        }

        String value = path.toLowerCase(Locale.ROOT);

        String allowedLessonCode =
                normalizeLessonCode(lessonCode);

        if (BLOCKED_PATHS.contains(value)) {
            return false;
        }

        // 当前实验对应的漏洞目录
        if (value.equals(
                allowedLessonCode.substring(
                        0,
                        allowedLessonCode.length() - 1
                )
        ) || value.startsWith(allowedLessonCode)) {
            return true;
        }

        // DVWA 公共静态资源
        return value.startsWith("dvwa/css/")
                || value.startsWith("dvwa/js/")
                || value.startsWith("dvwa/images/")
                || value.equals("favicon.ico")
                || value.startsWith("favicon");
    }

    private String rewriteLocation(
            String location,
            DvwaSession session,
            Long taskId) {

        String base = session.getBaseUrl();

        if (location.startsWith(base)) {
            String path = location.substring(base.length());

            return rewriteUrlPath(path, taskId);
        }

        if (location.startsWith("/")) {
            return rewriteUrlPath(location, taskId);
        }

        return location;
    }

    private String rewriteUrlPath(
            String path,
            Long taskId) {

        String prefix = "/student/lab/" + taskId;

        if (path.startsWith(prefix + "/")
                || path.equals(prefix)) {
            return path;
        }

        return prefix + path;
    }

    /**
     * 改写HTML中的绝对路径和相对路径。
     * 例如：
     * dvwa/css/main.css
     * /dvwa/css/main.css
     * vulnerabilities/xss_r/
     */
    private String rewriteHtml(
            String html,
            Long taskId) {

        Matcher matcher =
                HTML_URL_PATTERN.matcher(html);

        StringBuffer result = new StringBuffer();

        while (matcher.find()) {

            String attribute = matcher.group(1);
            String quote = matcher.group(2);
            String originalUrl = matcher.group(3);

            String rewrittenUrl =
                    rewriteResourceUrl(
                            originalUrl,
                            taskId
                    );

            String replacement =
                    attribute + "=" + quote
                            + rewrittenUrl + quote;

            matcher.appendReplacement(
                    result,
                    Matcher.quoteReplacement(replacement)
            );
        }

        matcher.appendTail(result);

        return result.toString();
    }

    /**
     * 精简 DVWA 左侧导航菜单。
     *
     * 仅保留：
     * 1. XSS (Reflected)
     * 2. XSS (Stored)
     * 3. XSS (DOM)
     *
     * 不修改实验主体内容。
     */
    /**
     * 根据当前实验配置动态生成左侧导航。
     *
     * 所有 DVWA 实验共用此方法，
     * 不再固定显示三个 XSS 菜单。
     */
    private String filterExperimentNavigation(
            String html,
            Long taskId,
            String normalizedPath,
            Experiment experiment) {

        if (html == null || html.isBlank()) {
            return html;
        }

        String lessonCode =
                normalizeLessonCode(experiment.getLessonCode());

        String currentPath = normalizedPath == null
                ? ""
                : normalizedPath.toLowerCase(Locale.ROOT);

        String menuPath = "/student/lab/"
                + taskId
                + "/"
                + lessonCode;

        String experimentName = escapeHtml(
                experiment.getName() == null
                        ? "当前实验"
                        : experiment.getName()
        );

        StringBuilder menu = new StringBuilder();

        menu.append("<ul class=\"menuBlocks\">");

        menu.append("<li class=\"selected\">")
                .append("<a href=\"")
                .append(menuPath)
                .append("\">")
                .append(experimentName)
                .append("</a>")
                .append("</li>");

        menu.append("</ul>");

        Matcher matcher = NAV_MENU_PATTERN.matcher(html);

        if (!matcher.find()) {
            return html;
        }

        String replacement =
                matcher.group(1)
                        + menu
                        + matcher.group(2);

        return matcher.replaceFirst(
                Matcher.quoteReplacement(replacement)
        );
    }

    /**
     * HTML 文本转义，避免实验名称破坏导航 HTML。
     */
    private String escapeHtml(String value) {

        if (value == null) {
            return "";
        }

        return value
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;");
    }



    /**
     * 统一美化所有经过 DVWA 代理的实验页面。
     *
     * 直接向 HTML 的 head 中注入 CSS，
     * 不依赖外部 main.css 的请求路径。
     */
    private String enhanceDvwaHtml(String html) {

        if (html == null || html.isBlank()) {
            return html;
        }

        String style = """
            <style id="platform-dvwa-theme">

            /* ===== 页面整体 ===== */

            body.home {
                background: #f3f6fb !important;
                color: #263449 !important;
                font-family: "Microsoft YaHei", Arial, sans-serif !important;
                font-size: 14px !important;
                min-width: 0 !important;
            }

            /* 隐藏 DVWA 顶部 Logo */
            #header {
                display: none !important;
            }

            /* 隐藏 DVWA 底部页脚 */
            #footer {
                display: none !important;
            }

            /* ===== 页面容器 ===== */

            #container {
                width: calc(100% - 48px) !important;
                max-width: 1180px !important;
                min-width: 0 !important;
                height: auto !important;
                margin: 28px auto !important;
                padding: 0 !important;
                background: transparent !important;
                font-size: 14px !important;
            }

            /* ===== 左侧导航 ===== */

            #main_menu {
                float: left !important;
                width: 220px !important;
                height: auto !important;
                padding: 0 !important;
                margin: 0 !important;
                background: transparent !important;
            }

            #main_menu_padded {
                padding: 0 !important;
            }

            #main_menu ul.menuBlocks {
                margin: 0 !important;
                padding: 0 !important;
            }

            #main_menu li {
                list-style: none !important;
                margin: 0 0 12px 0 !important;
                padding: 0 !important;
                border: 1px solid #e2e8f0 !important;
                border-radius: 9px !important;
                background: #ffffff !important;
                overflow: hidden !important;
                transition: all .2s ease !important;
            }

            #main_menu li a {
                display: block !important;
                padding: 15px 17px !important;
                color: #475569 !important;
                font-size: 14px !important;
                font-weight: 600 !important;
                text-decoration: none !important;
            }

            #main_menu li:hover {
                background: #f0fdf4 !important;
                border-color: #86c995 !important;
            }

            #main_menu li.selected {
                background: #eaf7ed !important;
                border-color: #70b982 !important;
            }

            #main_menu li.selected a {
                color: #23834a !important;
            }

            /* ===== 实验内容区域 ===== */

            #main_body {
                float: none !important;
                width: auto !important;
                min-height: 480px !important;
                margin-left: 244px !important;
                padding: 30px 34px !important;
                background: #ffffff !important;
                border: 1px solid #e8edf4 !important;
                border-radius: 12px !important;
                box-shadow: 0 3px 14px rgba(31,45,61,.04) !important;
                box-sizing: border-box !important;
                font-size: 14px !important;
                line-height: 1.7 !important;
            }

            #main_body h1 {
                margin: 0 0 22px 0 !important;
                color: #263449 !important;
                font-size: 25px !important;
                font-weight: 700 !important;
                line-height: 1.4 !important;
            }

            #main_body h2 {
                margin: 24px 0 14px !important;
                color: #334155 !important;
                font-size: 20px !important;
            }

            #main_body h3 {
                color: #475569 !important;
            }

            /* ===== 实验操作区域 ===== */

            #main_body .vulnerable_code_area {
                padding: 22px !important;
                margin: 18px 0 24px !important;
                background: #f8fafc !important;
                border: 1px solid #e2e8f0 !important;
                border-radius: 9px !important;
                box-sizing: border-box !important;
            }

            #main_body input[type="text"],
            #main_body input[type="password"],
            #main_body textarea,
            #main_body select {
                max-width: 100% !important;
                padding: 9px 12px !important;
                border: 1px solid #cbd5e1 !important;
                border-radius: 6px !important;
                background: #ffffff !important;
                color: #334155 !important;
                box-sizing: border-box !important;
            }

            #main_body input:focus,
            #main_body textarea:focus,
            #main_body select:focus {
                border-color: #70b982 !important;
                box-shadow: 0 0 0 3px rgba(70,160,95,.12) !important;
                outline: none !important;
            }

            #main_body input[type="submit"],
            #main_body input[type="button"],
            #main_body button {
                padding: 9px 17px !important;
                border: 1px solid #32965a !important;
                border-radius: 6px !important;
                background: #32965a !important;
                color: #ffffff !important;
                font-weight: 600 !important;
                cursor: pointer !important;
            }

            #main_body input[type="submit"]:hover,
            #main_body input[type="button"]:hover,
            #main_body button:hover {
                background: #267b48 !important;
            }

            #main_body a {
                color: #32965a !important;
            }

            #main_body img {
                max-width: 100% !important;
                height: auto !important;
            }

            #main_body pre {
                max-width: 100% !important;
                overflow-x: auto !important;
            }

            /* ===== 隐藏左下角环境信息 ===== */

            #system_info {
                display: block !important;
                clear: both !important;
                min-height: 0 !important;
                padding: 12px 0 0 !important;
                margin: 0 0 0 244px !important;
                background: transparent !important;
                text-align: right !important;
            }

            #system_info > div[align="left"] {
                display: none !important;
            }

            #system_info input {
                margin-left: 8px !important;
                border-radius: 6px !important;
            }

            /* ===== 小屏幕适配 ===== */

            @media screen and (max-width: 760px) {

                #container {
                    width: calc(100% - 24px) !important;
                    margin: 12px auto !important;
                }

                #main_menu {
                    float: none !important;
                    width: 100% !important;
                    margin-bottom: 16px !important;
                }

                #main_menu li {
                    margin-bottom: 7px !important;
                }

                #main_body {
                    width: 100% !important;
                    margin-left: 0 !important;
                    min-height: 350px !important;
                    padding: 20px 16px !important;
                }

                #main_body h1 {
                    font-size: 21px !important;
                }

                #system_info {
                    margin-left: 0 !important;
                }
            }

            </style>
            """;

        // 防止重复注入
        if (html.contains("id=\"platform-dvwa-theme\"")) {
            return html;
        }

        // 在 head 结束标签前注入样式
        Pattern headPattern = Pattern.compile(
                "(?i)</head>"
        );

        Matcher matcher = headPattern.matcher(html);

        if (!matcher.find()) {
            return html;
        }

        return matcher.replaceFirst(
                Matcher.quoteReplacement(
                        style + "</head>"
                )
        );
    }


    /**
     * 优化 DVWA 实验页面的整体布局。
     *
     * 调整内容：
     * 1. 隐藏顶部 Logo 区域。
     * 2. 隐藏底部页脚。
     * 3. 隐藏左下角用户及环境信息。
     * 4. 保留 View Source 和 View Help 按钮。
     * 5. 优化左侧实验导航。
     * 6. 优化右侧实验主体布局。
     * 7. 统一页面颜色、字体、表单和按钮。
     *
     * 仅通过追加 CSS 实现，不修改 DVWA 原始文件。
     */
    private String enhanceDvwaStyle(String css) {

        StringBuilder style = new StringBuilder();

        style.append("\n\n");

        style.append("/* ===== Java Web 平台 DVWA 页面优化 ===== */\n");

        // 页面整体背景
        style.append("""
            body.home {
                background: #f3f6fb !important;
                color: #263449 !important;
                font-family: "Microsoft YaHei", Arial, sans-serif !important;
                font-size: 14px !important;
                min-width: 0 !important;
            }

            /* 隐藏顶部 Logo */
            #header {
                display: none !important;
            }

            /* 隐藏底部 DVWA 页脚 */
            #footer {
                display: none !important;
            }

            /* 页面主体容器 */
            #container {
                width: calc(100% - 48px) !important;
                max-width: 1180px !important;
                min-width: 0 !important;
                height: auto !important;
                margin: 28px auto !important;
                padding: 0 !important;
                background: transparent !important;
                font-size: 14px !important;
            }

            /* 左侧实验导航 */
            #main_menu {
                float: left !important;
                width: 220px !important;
                height: auto !important;
                padding: 0 !important;
                margin: 0 !important;
                background: transparent !important;
            }

            #main_menu_padded {
                padding: 0 !important;
            }

            #main_menu ul.menuBlocks {
                margin: 0 !important;
                padding: 0 !important;
            }

            #main_menu li {
                list-style: none !important;
                margin: 0 0 12px 0 !important;
                padding: 0 !important;
                border: 1px solid #e2e8f0 !important;
                border-radius: 9px !important;
                background: #ffffff !important;
                overflow: hidden !important;
                transition: all .2s ease !important;
            }

            #main_menu li a {
                display: block !important;
                padding: 15px 17px !important;
                color: #475569 !important;
                font-size: 14px !important;
                font-weight: 600 !important;
                text-decoration: none !important;
            }

            #main_menu li:hover {
                background: #f0fdf4 !important;
                border-color: #86c995 !important;
            }

            #main_menu li.selected {
                background: #eaf7ed !important;
                border-color: #70b982 !important;
            }

            #main_menu li.selected a {
                color: #23834a !important;
            }

            /* 右侧实验主体 */
            #main_body {
                float: none !important;
                width: auto !important;
                min-height: 480px !important;
                margin-left: 244px !important;
                padding: 30px 34px !important;
                background: #ffffff !important;
                border: 1px solid #e8edf4 !important;
                border-radius: 12px !important;
                box-shadow: 0 3px 14px rgba(31, 45, 61, .04) !important;
                box-sizing: border-box !important;
                font-size: 14px !important;
                line-height: 1.7 !important;
            }

            /* 实验标题 */
            #main_body h1 {
                margin: 0 0 22px 0 !important;
                color: #263449 !important;
                font-size: 25px !important;
                font-weight: 700 !important;
                line-height: 1.4 !important;
            }

            #main_body h2 {
                margin: 24px 0 14px !important;
                color: #334155 !important;
                font-size: 20px !important;
            }

            #main_body h3 {
                color: #475569 !important;
            }

            /* 漏洞实验操作区域 */
            #main_body .vulnerable_code_area {
                padding: 22px !important;
                margin: 18px 0 24px !important;
                background: #f8fafc !important;
                border: 1px solid #e2e8f0 !important;
                border-radius: 9px !important;
                box-sizing: border-box !important;
            }

            /* 输入框 */
            #main_body input[type="text"],
            #main_body input[type="password"],
            #main_body textarea,
            #main_body select {
                max-width: 100% !important;
                padding: 9px 12px !important;
                border: 1px solid #cbd5e1 !important;
                border-radius: 6px !important;
                background: #ffffff !important;
                color: #334155 !important;
                outline: none !important;
                box-sizing: border-box !important;
            }

            #main_body input:focus,
            #main_body textarea:focus,
            #main_body select:focus {
                border-color: #70b982 !important;
                box-shadow: 0 0 0 3px rgba(70, 160, 95, .12) !important;
            }

            /* 按钮 */
            #main_body input[type="submit"],
            #main_body input[type="button"],
            #main_body button {
                padding: 9px 17px !important;
                border: 1px solid #32965a !important;
                border-radius: 6px !important;
                background: #32965a !important;
                color: #ffffff !important;
                font-weight: 600 !important;
                cursor: pointer !important;
                transition: all .2s ease !important;
            }

            #main_body input[type="submit"]:hover,
            #main_body input[type="button"]:hover,
            #main_body button:hover {
                background: #267b48 !important;
            }

            /* 实验说明和链接 */
            #main_body a {
                color: #32965a !important;
                text-decoration: none !important;
            }

            #main_body a:hover {
                text-decoration: underline !important;
            }

            /* 隐藏左下角用户及环境信息，保留右侧功能按钮 */
            #system_info {
                display: block !important;
                clear: both !important;
                height: auto !important;
                min-height: 0 !important;
                padding: 12px 0 0 !important;
                margin: 0 0 0 244px !important;
                background: transparent !important;
                text-align: right !important;
            }

            #system_info > div[align="left"] {
                display: none !important;
            }

            #system_info input {
                margin-left: 8px !important;
                border-radius: 6px !important;
            }

            /* 清除浮动 */
            .clear {
                clear: both !important;
            }

            /* 消息提示 */
            #main_body .message {
                width: auto !important;
                max-width: 100% !important;
                padding: 12px 15px !important;
                border-radius: 7px !important;
                box-sizing: border-box !important;
            }

            /* 图片和代码块适配 */
            #main_body img {
                max-width: 100% !important;
                height: auto !important;
            }

            #main_body pre {
                max-width: 100% !important;
                overflow-x: auto !important;
            }

            /* 小屏幕适配 */
            @media screen and (max-width: 760px) {
                #container {
                    width: calc(100% - 24px) !important;
                    margin: 12px auto !important;
                }

                #main_menu {
                    float: none !important;
                    width: 100% !important;
                    margin-bottom: 16px !important;
                }

                #main_menu li {
                    margin-bottom: 7px !important;
                }

                #main_menu li a {
                    padding: 11px 14px !important;
                }

                #main_body {
                    margin-left: 0 !important;
                    width: 100% !important;
                    min-height: 350px !important;
                    padding: 20px 16px !important;
                }

                #main_body h1 {
                    font-size: 21px !important;
                }

                #system_info {
                    margin-left: 0 !important;
                }
            }

            /* ===== DVWA 页面优化结束 ===== */
            """);

        return css + style;
    }


    private String rewriteCss(
            String css,
            Long taskId) {

        Matcher matcher =
                CSS_URL_PATTERN.matcher(css);

        StringBuffer result = new StringBuffer();

        while (matcher.find()) {

            String quote = matcher.group(1);
            String originalUrl = matcher.group(2);

            String rewrittenUrl =
                    rewriteResourceUrl(
                            originalUrl,
                            taskId
                    );

            String replacement =
                    "url(" + quote + rewrittenUrl + quote + ")";

            matcher.appendReplacement(
                    result,
                    Matcher.quoteReplacement(replacement)
            );
        }

        matcher.appendTail(result);

        return result.toString();
    }

    private String rewriteResourceUrl(
            String originalUrl,
            Long taskId) {

        if (originalUrl == null
                || originalUrl.isBlank()
                || originalUrl.startsWith("#")
                || originalUrl.startsWith("data:")
                || originalUrl.startsWith("javascript:")
                || originalUrl.startsWith("http://")
                || originalUrl.startsWith("https://")
                || originalUrl.startsWith("//")) {

            return originalUrl;
        }

        String value = originalUrl;

        if (value.startsWith("/")) {
            return rewriteUrlPath(value, taskId);
        }

        if (value.startsWith("dvwa/")
                || value.startsWith("vulnerabilities/")
                || value.startsWith("index.php")
                || value.startsWith("favicon")) {

            return "/student/lab/" + taskId + "/" + value;
        }

        return originalUrl;
    }

    private ResponseEntity<byte[]> textResponse(
            HttpStatus status,
            String message) {

        return ResponseEntity
                .status(status)
                .contentType(
                        new MediaType(
                                "text",
                                "plain",
                                StandardCharsets.UTF_8
                        )
                )
                .body(
                        message.getBytes(
                                StandardCharsets.UTF_8
                        )
                );
    }
}
