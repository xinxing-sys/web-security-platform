
package com.websecurity.platform.service.impl;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * DVWA自动登录及会话管理器。
 *
 * 每个实验任务维护独立的HTTP客户端和Cookie会话。
 * 后续反向代理将复用这里保存的登录会话。
 */
@Component
public class DvwaSessionManager {

    private static final int MIN_PORT = 4292;
    private static final int MAX_PORT = 4399;

    private static final Duration REQUEST_TIMEOUT =
            Duration.ofSeconds(20);

    private static final Pattern TOKEN_INPUT_PATTERN =
            Pattern.compile(
                    "(?is)<input\\b(?=[^>]*\\bname\\s*=\\s*['\"]user_token['\"])([^>]*)>"
            );

    private static final Pattern VALUE_PATTERN =
            Pattern.compile(
                    "(?is)\\bvalue\\s*=\\s*(['\"])(.*?)\\1"
            );

    @Value("${app.docker.dvwa-username:admin}")
    private String username;

    @Value("${app.docker.dvwa-password:password}")
    private String password;

    /**
     * taskId -> DVWA登录会话。
     */
    private final ConcurrentHashMap<Long, DvwaSession> sessions =
            new ConcurrentHashMap<>();

    /**
     * 对指定任务执行DVWA自动登录。
     */
    public synchronized void authenticate(
            Long taskId,
            int port) {

        if (taskId == null || taskId <= 0) {
            throw new IllegalArgumentException(
                    "实验任务ID无效"
            );
        }

        validatePort(port);

        String baseUrl = "http://127.0.0.1:" + port;

        CookieManager cookieManager =
                new CookieManager(
                        null,
                        CookiePolicy.ACCEPT_ALL
                );

        HttpClient client = HttpClient.newBuilder()
                .cookieHandler(cookieManager)
                .connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();

        try {

            // 第一步：访问登录页面，建立PHP Session。
            HttpResponse<String> loginPage =
                    sendGet(
                            client,
                            baseUrl + "/login.php"
                    );

            if (loginPage.statusCode() != 200) {
                throw new IllegalStateException(
                        "DVWA登录页面访问失败，HTTP状态码："
                                + loginPage.statusCode()
                );
            }

            // 第二步：提取登录页面中的CSRF Token。
            String token = extractToken(
                    loginPage.body()
            );

            if (token == null || token.isBlank()) {
                throw new IllegalStateException(
                        "无法获取DVWA登录CSRF Token"
                );
            }

            // 第三步：提交登录表单。
            String formData =
                    "username=" + encode(username)
                            + "&password=" + encode(password)
                            + "&Login=" + encode("Login")
                            + "&user_token=" + encode(token);

            HttpRequest loginRequest =
                    HttpRequest.newBuilder()
                            .uri(URI.create(baseUrl + "/login.php"))
                            .timeout(REQUEST_TIMEOUT)
                            .header(
                                    "Content-Type",
                                    "application/x-www-form-urlencoded"
                            )
                            .header(
                                    "Referer",
                                    baseUrl + "/login.php"
                            )
                            .POST(
                                    HttpRequest.BodyPublishers.ofString(
                                            formData,
                                            StandardCharsets.UTF_8
                                    )
                            )
                            .build();

            HttpResponse<String> loginResponse =
                    client.send(
                            loginRequest,
                            HttpResponse.BodyHandlers.ofString(
                                    StandardCharsets.UTF_8
                            )
                    );

            if (loginResponse.statusCode() < 200
                    || loginResponse.statusCode() >= 400) {

                throw new IllegalStateException(
                        "DVWA登录请求失败，HTTP状态码："
                                + loginResponse.statusCode()
                );
            }

            // 第四步：访问需要认证的首页，验证登录状态。
            HttpResponse<String> indexPage =
                    sendGet(
                            client,
                            baseUrl + "/index.php"
                    );

            if (indexPage.statusCode() != 200) {
                throw new IllegalStateException(
                        "DVWA首页访问失败，HTTP状态码："
                                + indexPage.statusCode()
                );
            }

            String html = indexPage.body();

            boolean authenticated =
                    html.contains("Username:")
                            && html.contains("Security Level:");

            if (!authenticated) {
                throw new IllegalStateException(
                        "DVWA自动登录验证失败，请检查账号密码及实例状态"
                );
            }

            // 第五步：登录成功后保存客户端和Cookie会话。
            DvwaSession dvwaSession =
                    new DvwaSession(
                            taskId,
                            port,
                            baseUrl,
                            client,
                            cookieManager
                    );

            sessions.put(taskId, dvwaSession);

        } catch (IOException e) {

            throw new IllegalStateException(
                    "DVWA自动登录通信失败：" + e.getMessage(),
                    e
            );

        } catch (InterruptedException e) {

            Thread.currentThread().interrupt();

            throw new IllegalStateException(
                    "DVWA自动登录过程被中断",
                    e
            );
        }
    }

    /**
     * 获取指定任务的登录会话。
     *
     * 后续反向代理会使用该客户端访问DVWA。
     */
    public DvwaSession getSession(Long taskId) {

        if (taskId == null) {
            return null;
        }

        return sessions.get(taskId);
    }

    /**
     * 移除指定任务的会话。
     */
    public void removeSession(Long taskId) {

        if (taskId != null) {
            sessions.remove(taskId);
        }
    }

    /**
     * 发送GET请求。
     */
    private HttpResponse<String> sendGet(
            HttpClient client,
            String url)
            throws IOException, InterruptedException {

        HttpRequest request =
                HttpRequest.newBuilder()
                        .uri(URI.create(url))
                        .timeout(REQUEST_TIMEOUT)
                        .GET()
                        .build();

        return client.send(
                request,
                HttpResponse.BodyHandlers.ofString(
                        StandardCharsets.UTF_8
                )
        );
    }

    /**
     * 提取HTML隐藏表单中的user_token。
     */
    private String extractToken(String html) {

        if (html == null || html.isBlank()) {
            return null;
        }

        Matcher inputMatcher =
                TOKEN_INPUT_PATTERN.matcher(html);

        if (!inputMatcher.find()) {
            return null;
        }

        String attributes = inputMatcher.group(1);

        Matcher valueMatcher =
                VALUE_PATTERN.matcher(attributes);

        if (!valueMatcher.find()) {
            return null;
        }

        return valueMatcher.group(2);
    }

    /**
     * URL表单编码。
     */
    private String encode(String value) {

        return URLEncoder.encode(
                value,
                StandardCharsets.UTF_8
        );
    }

    /**
     * 校验DVWA实例端口。
     */
    private void validatePort(int port) {

        if (port < MIN_PORT || port > MAX_PORT) {
            throw new IllegalArgumentException(
                    "DVWA实例端口不在允许范围内"
            );
        }
    }

    /**
     * 一个任务对应一个独立DVWA会话。
     */
    public static class DvwaSession {

        private final Long taskId;
        private final int port;
        private final String baseUrl;
        private final HttpClient client;
        private final CookieManager cookieManager;

        public DvwaSession(
                Long taskId,
                int port,
                String baseUrl,
                HttpClient client,
                CookieManager cookieManager) {

            this.taskId = taskId;
            this.port = port;
            this.baseUrl = baseUrl;
            this.client = client;
            this.cookieManager = cookieManager;
        }

        public Long getTaskId() {
            return taskId;
        }

        public int getPort() {
            return port;
        }

        public String getBaseUrl() {
            return baseUrl;
        }

        public HttpClient getClient() {
            return client;
        }

        public CookieManager getCookieManager() {
            return cookieManager;
        }
    }
}
