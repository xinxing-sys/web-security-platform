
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
 * 先检查数据库是否已经初始化。
 * 已初始化时直接跳过，避免重启实例时重置实验数据。
 * 未初始化时才执行setup.php数据库初始化流程。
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

            // 第一步：先检查是否已经初始化。
            HttpResponse<String> firstLoginPage =
                    sendGet(client, baseUrl + "/login.php");

            if (firstLoginPage.statusCode() != 200) {
                throw new IllegalStateException(
                        "无法访问DVWA登录页面，HTTP状态码："
                                + firstLoginPage.statusCode()
                );
            }

            if (isDatabaseInitialized(firstLoginPage.body())) {
                // 已经初始化，绝不再次提交Create / Reset Database。
                return;
            }

            // 第二步：未初始化时才访问setup.php。
            HttpResponse<String> setupPage =
                    sendGet(client, baseUrl + "/setup.php");

            if (setupPage.statusCode() < 200
                    || setupPage.statusCode() >= 400) {

                throw new IllegalStateException(
                        "无法访问DVWA初始化页面，HTTP状态码："
                                + setupPage.statusCode()
                );
            }

            String token = extractToken(setupPage.body());

            if (token == null || token.isBlank()) {
                throw new IllegalStateException(
                        "未能从DVWA初始化页面获取CSRF Token"
                );
            }

            // 第三步：使用同一个Cookie和Token提交初始化请求。
            String formData =
                    "create_db="
                            + encode("Create / Reset Database")
                            + "&user_token="
                            + encode(token);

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

            // 第四步：重新检查登录页面。
            HttpResponse<String> finalLoginPage =
                    sendGet(client, baseUrl + "/login.php");

            if (finalLoginPage.statusCode() != 200
                    || !isDatabaseInitialized(finalLoginPage.body())) {

                throw new IllegalStateException(
                        "DVWA数据库初始化验证失败，请检查实例日志"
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
     * 判断DVWA数据库是否已经初始化。
     */
    private boolean isDatabaseInitialized(String html) {

        if (html == null || html.isBlank()) {
            return false;
        }

        boolean loginFormExists =
                html.contains("name=\"username\"")
                        || html.contains("name='username'");

        boolean databaseNotInitialized =
                html.contains("First time using DVWA")
                        || html.contains("Need to run 'setup.php'");

        return loginFormExists && !databaseNotInitialized;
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
