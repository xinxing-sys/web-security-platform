
package com.websecurity.platform.service.impl;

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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * DVWA自动初始化组件。
 *
 * 通过一次无效登录探测数据库是否已经初始化：
 * 1. 数据库已初始化：无效登录返回login.php，不执行重置。
 * 2. 数据库未初始化：无效登录被重定向到setup.php，再执行初始化。
 *
 * 全程使用同一个CookieManager，保持PHP Session和CSRF Token一致。
 */
@Component
public class DvwaInitializer {

    private static final Pattern TOKEN_INPUT_PATTERN =
            Pattern.compile(
                    "(?is)<input\\b(?=[^>]*\\bname\\s*=\\s*['\"]user_token['\"])([^>]*)>"
            );

    private static final Pattern VALUE_PATTERN =
            Pattern.compile(
                    "(?is)\\bvalue\\s*=\\s*(['\"])(.*?)\\1"
            );

    private static final Duration REQUEST_TIMEOUT =
            Duration.ofSeconds(20);

    private static final String PROBE_USERNAME =
            "__dvwa_initialization_probe__";

    private static final String PROBE_PASSWORD =
            "__dvwa_invalid_probe_password__";

    /**
     * 自动初始化指定端口的DVWA实例。
     */
    public void initialize(int port) {

        if (port < 4292 || port > 4399) {
            throw new IllegalArgumentException(
                    "DVWA实例端口不在允许范围内"
            );
        }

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

            // 第一步：获取登录页面和当前PHP Session的CSRF Token。
            HttpResponse<String> loginPage =
                    sendGet(client, baseUrl + "/login.php");

            if (loginPage.statusCode() != 200) {
                throw new IllegalStateException(
                        "无法访问DVWA登录页面，HTTP状态码："
                                + loginPage.statusCode()
                );
            }

            String loginToken = extractToken(loginPage.body());

            if (loginToken == null || loginToken.isBlank()) {
                throw new IllegalStateException(
                        "无法获取DVWA登录页面CSRF Token"
                );
            }

            // 第二步：提交一次无效登录，安全探测users表是否存在。
            HttpResponse<String> probeResponse =
                    sendLoginProbe(
                            client,
                            baseUrl,
                            loginToken
                    );

            String probePath =
                    probeResponse.uri().getPath();

            if ("/login.php".equals(probePath)) {
                // 已初始化：无效登录留在login.php。
                // 绝不执行Create / Reset Database。
                return;
            }

            if (!"/setup.php".equals(probePath)) {
                throw new IllegalStateException(
                        "DVWA初始化状态探测出现异常，最终路径："
                                + probePath
                );
            }

            // 第三步：未初始化，使用同一PHP Session访问setup.php。
            HttpResponse<String> setupPage = probeResponse;

            if (setupPage.statusCode() != 200) {
                setupPage = sendGet(
                        client,
                        baseUrl + "/setup.php"
                );
            }

            String setupToken = extractToken(setupPage.body());

            if (setupToken == null || setupToken.isBlank()) {
                throw new IllegalStateException(
                        "未能从DVWA初始化页面获取CSRF Token"
                );
            }

            // 第四步：提交数据库初始化请求。
            String formData =
                    "create_db="
                            + encode("Create / Reset Database")
                            + "&user_token="
                            + encode(setupToken);

            HttpRequest initializeRequest =
                    HttpRequest.newBuilder()
                            .uri(URI.create(baseUrl + "/setup.php"))
                            .timeout(REQUEST_TIMEOUT)
                            .header(
                                    "Content-Type",
                                    "application/x-www-form-urlencoded"
                            )
                            .header(
                                    "Referer",
                                    baseUrl + "/setup.php"
                            )
                            .POST(
                                    HttpRequest.BodyPublishers.ofString(
                                            formData,
                                            StandardCharsets.UTF_8
                                    )
                            )
                            .build();

            HttpResponse<String> initializeResponse =
                    client.send(
                            initializeRequest,
                            HttpResponse.BodyHandlers.ofString(
                                    StandardCharsets.UTF_8
                            )
                    );

            if (initializeResponse.statusCode() < 200
                    || initializeResponse.statusCode() >= 400) {

                throw new IllegalStateException(
                        "DVWA数据库初始化请求失败，HTTP状态码："
                                + initializeResponse.statusCode()
                );
            }

            // 第五步：重新访问登录页并再次探测。
            HttpResponse<String> finalLoginPage =
                    sendGet(client, baseUrl + "/login.php");

            if (finalLoginPage.statusCode() != 200) {
                throw new IllegalStateException(
                        "DVWA初始化后无法访问登录页面"
                );
            }

            String finalToken = extractToken(finalLoginPage.body());

            if (finalToken == null || finalToken.isBlank()) {
                throw new IllegalStateException(
                        "DVWA初始化后无法获取登录CSRF Token"
                );
            }

            HttpResponse<String> finalProbe =
                    sendLoginProbe(
                            client,
                            baseUrl,
                            finalToken
                    );

            if (!"/login.php".equals(
                    finalProbe.uri().getPath()
            )) {
                throw new IllegalStateException(
                        "DVWA数据库初始化验证失败，最终响应路径："
                                + finalProbe.uri().getPath()
                );
            }

        } catch (IOException e) {

            throw new IllegalStateException(
                    "DVWA自动初始化通信失败：" + e.getMessage(),
                    e
            );

        } catch (InterruptedException e) {

            Thread.currentThread().interrupt();

            throw new IllegalStateException(
                    "DVWA自动初始化过程被中断",
                    e
            );
        }
    }

    /**
     * 提交无效登录，用于判断users表是否存在。
     *
     * 不会修改数据库，也不会重置已有数据。
     */
    private HttpResponse<String> sendLoginProbe(
            HttpClient client,
            String baseUrl,
            String token)
            throws IOException, InterruptedException {

        String formData =
                "username=" + encode(PROBE_USERNAME)
                        + "&password=" + encode(PROBE_PASSWORD)
                        + "&Login=" + encode("Login")
                        + "&user_token=" + encode(token);

        HttpRequest request =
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

        return client.send(
                request,
                HttpResponse.BodyHandlers.ofString(
                        StandardCharsets.UTF_8
                )
        );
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
     * 从HTML隐藏表单中提取user_token。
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
     * 表单参数编码。
     */
    private String encode(String value) {

        return URLEncoder.encode(
                value,
                StandardCharsets.UTF_8
        );
    }
}
