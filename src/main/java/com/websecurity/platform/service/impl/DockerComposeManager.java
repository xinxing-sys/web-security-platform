package com.websecurity.platform.service.impl;

import com.websecurity.platform.config.DockerLabProperties;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

@Component
public class DockerComposeManager {

    private final DockerLabProperties properties;

    public DockerComposeManager(DockerLabProperties properties) {
        this.properties = properties;
    }

    /**
     * 为指定任务创建实例目录和环境变量文件。
     */
    public Path prepareInstance(String projectName, int port) {

        validateProjectName(projectName);
        validatePort(port);

        try {
            Path instancesRoot = Paths.get(
                    properties.getInstancesDir()
            ).toAbsolutePath().normalize();

            Path instanceDir = instancesRoot.resolve(projectName)
                    .normalize();

            if (!instanceDir.startsWith(instancesRoot)) {
                throw new IllegalArgumentException(
                        "实例目录不合法"
                );
            }

            Files.createDirectories(instanceDir);

            Path envFile = instanceDir.resolve(".env");

            Files.writeString(
                    envFile,
                    "DVWA_HOST_PORT=" + port + System.lineSeparator(),
                    StandardCharsets.UTF_8
            );

            return envFile;

        } catch (IOException e) {
            throw new IllegalStateException(
                    "创建靶场实例配置失败：" + e.getMessage(),
                    e
            );
        }
    }

    /**
     * 检查端口是否可用。
     */
    public boolean isPortAvailable(int port) {

        try (ServerSocket socket = new ServerSocket()) {

            socket.setReuseAddress(false);

            socket.bind(
                    new InetSocketAddress("127.0.0.1", port)
            );

            return true;

        } catch (IOException e) {
            return false;
        }
    }

    /**
     * 在配置范围内寻找可用端口。
     */
    public int findAvailablePort() {

        int start = properties.getPortStart();
        int end = properties.getPortEnd();

        if (start < 1024 || end > 65535 || start > end) {
            throw new IllegalStateException(
                    "Docker端口范围配置不正确"
            );
        }

        for (int port = start; port <= end; port++) {

            if (isPortAvailable(port)) {
                return port;
            }
        }

        throw new IllegalStateException(
                "没有可用的DVWA端口，请检查端口范围"
        );
    }

    /**
     * 启动指定Docker Compose项目。
     */
    public String start(
            String projectName,
            Path envFile) {

        validateProjectName(projectName);

        Path composeFile = getComposeFile();

        Path normalizedEnvFile = normalizeEnvFile(envFile);

        if (!Files.isRegularFile(composeFile)) {
            throw new IllegalStateException(
                    "Docker Compose模板不存在"
            );
        }

        if (!Files.isRegularFile(normalizedEnvFile)) {
            throw new IllegalStateException(
                    "实例环境变量文件不存在"
            );
        }

        List<String> command = new ArrayList<>();

        command.add(properties.getDockerExecutable());
        command.add("compose");
        command.add("-p");
        command.add(projectName);
        command.add("-f");
        command.add(composeFile.toString());
        command.add("--env-file");
        command.add(normalizedEnvFile.toString());
        command.add("up");
        command.add("-d");

        return execute(command);
    }

    /**
     * 查询指定服务的容器ID。
     */
    public String getContainerId(
            String projectName,
            Path envFile,
            String serviceName) {

        if (!"dvwa".equals(serviceName)
                && !"db".equals(serviceName)) {

            throw new IllegalArgumentException(
                    "不支持的容器服务名称"
            );
        }

        List<String> command = composeCommand(
                projectName,
                envFile
        );

        command.add("ps");
        command.add("-q");
        command.add(serviceName);

        String output = execute(command).trim();

        if (output.isEmpty()) {
            return null;
        }

        String[] lines = output.split("\\R");

        return lines[0].trim();
    }

    /**
     * 停止指定Docker Compose项目中的容器。
     *
     * 保留容器、网络和数据库数据卷。
     */
    public String stop(
            String projectName,
            Path envFile) {

        List<String> command = composeCommand(
                projectName,
                envFile
        );

        command.add("stop");

        return execute(command);
    }

    /**
     * 手动回收容器和网络。
     *
     * 不使用 -v，保留数据库数据卷。
     */
    public String reclaim(
            String projectName,
            Path envFile) {

        List<String> command = composeCommand(
                projectName,
                envFile
        );

        command.add("down");
        command.add("--remove-orphans");

        return execute(command);
    }

    /**
     * 自动过期专用：彻底销毁指定实例。
     *
     * 删除当前Compose项目的：
     * 1. 容器；
     * 2. 网络；
     * 3. 项目专属数据卷。
     *
     * 只有通过全部安全校验后才会执行Docker销毁命令。
     */
    public String destroyExpiredInstance(
            String projectName,
            Path envFile,
            int port) {

        // 1. 校验项目名称。
        validateProjectName(projectName);

        // 2. 校验端口。
        validatePort(port);

        // 3. 校验Compose模板。
        Path composeFile = getComposeFile();

        if (!Files.isRegularFile(composeFile)) {
            throw new IllegalStateException(
                    "Docker Compose模板不存在，拒绝销毁实例"
            );
        }

        // 4. 校验实例根目录。
        Path instancesRoot = Paths.get(
                properties.getInstancesDir()
        ).toAbsolutePath().normalize();

        // 5. 计算当前实例目录。
        Path instanceDir = instancesRoot
                .resolve(projectName)
                .normalize();

        if (!instanceDir.startsWith(instancesRoot)
                || instanceDir.equals(instancesRoot)) {

            throw new IllegalArgumentException(
                    "实例目录校验失败，拒绝销毁"
            );
        }

        if (!Files.isDirectory(instanceDir)) {
            throw new IllegalStateException(
                    "实例目录不存在，拒绝销毁"
            );
        }

        // 6. 校验.env文件路径必须精确匹配当前实例目录。
        if (envFile == null) {
            throw new IllegalArgumentException(
                    "实例环境变量文件不能为空"
            );
        }

        Path normalizedEnvFile = envFile
                .toAbsolutePath()
                .normalize();

        Path expectedEnvFile = instanceDir
                .resolve(".env")
                .normalize();

        if (!normalizedEnvFile.equals(expectedEnvFile)) {
            throw new IllegalArgumentException(
                    "环境变量文件路径与实例目录不匹配，拒绝销毁"
            );
        }

        if (!Files.isRegularFile(normalizedEnvFile)) {
            throw new IllegalStateException(
                    "实例.env文件不存在，拒绝销毁"
            );
        }

        // 7. 严格检查.env文件内容。
        validateEnvFile(normalizedEnvFile, port);

        // 8. 所有校验通过后才构造销毁命令。
        List<String> command = new ArrayList<>();

        command.add(properties.getDockerExecutable());
        command.add("compose");
        command.add("-p");
        command.add(projectName);
        command.add("-f");
        command.add(composeFile.toString());
        command.add("--env-file");
        command.add(normalizedEnvFile.toString());
        command.add("down");
        command.add("--remove-orphans");
        command.add("--volumes");

        // 9. 执行销毁。
        return execute(command);
    }

    /**
     * 严格校验实例.env文件。
     *
     * 只允许存在一条：
     * DVWA_HOST_PORT=指定端口
     *
     * 不允许额外环境变量、重复配置或端口不匹配。
     */
    private void validateEnvFile(
            Path envFile,
            int expectedPort) {

        try {

            List<String> lines = Files.readAllLines(
                    envFile,
                    StandardCharsets.UTF_8
            );

            List<String> nonEmptyLines = new ArrayList<>();

            for (String line : lines) {

                if (line == null || line.isEmpty()) {
                    continue;
                }

                nonEmptyLines.add(line);
            }

            if (nonEmptyLines.size() != 1) {
                throw new IllegalArgumentException(
                        ".env文件内容不符合实例配置格式，拒绝销毁"
                );
            }

            String expectedLine =
                    "DVWA_HOST_PORT=" + expectedPort;

            if (!expectedLine.equals(nonEmptyLines.get(0))) {
                throw new IllegalArgumentException(
                        ".env文件端口与数据库记录不一致，拒绝销毁"
                );
            }

        } catch (IOException e) {

            throw new IllegalStateException(
                    "读取实例.env文件失败，拒绝销毁",
                    e
            );
        }
    }


    /**
     * 检查容器是否处于运行状态。
     *
     * 容器已经被删除时返回 false，
     * 不让历史实例的失效容器ID影响管理员列表查询。
     */
    public boolean isContainerRunning(String containerId) {

        if (containerId == null
                || !containerId.matches("[a-fA-F0-9]{12,64}")) {

            return false;
        }

        List<String> command = new ArrayList<>();

        command.add(properties.getDockerExecutable());
        command.add("inspect");
        command.add("-f");
        command.add("{{.State.Running}}");
        command.add(containerId);

        try {

            String output = execute(command).trim();

            return "true".equalsIgnoreCase(output);

        } catch (IllegalStateException e) {

            String message = e.getMessage();

            if (message != null) {

                String lowerMessage = message.toLowerCase(
                        java.util.Locale.ROOT
                );

                if (lowerMessage.contains("no such object")
                        || lowerMessage.contains("no such container")) {

                    return false;
                }
            }

            throw e;
        }
    }


    /**
     * 等待Web容器启动。
     */
    public void waitForWebContainer(String containerId) {

        Integer timeout = properties.getStartTimeoutSeconds();

        if (timeout == null || timeout < 1) {
            timeout = 180;
        }

        long deadline = System.nanoTime()
                + TimeUnit.SECONDS.toNanos(timeout);

        while (System.nanoTime() < deadline) {

            if (isContainerRunning(containerId)) {
                return;
            }

            try {

                Thread.sleep(2000);

            } catch (InterruptedException e) {

                Thread.currentThread().interrupt();

                throw new IllegalStateException(
                        "等待DVWA启动时被中断",
                        e
                );
            }
        }

        throw new IllegalStateException(
                "DVWA容器启动超时"
        );
    }

    /**
     * 构造Compose命令。
     */
    private List<String> composeCommand(
            String projectName,
            Path envFile) {

        validateProjectName(projectName);

        Path normalizedEnvFile = normalizeEnvFile(envFile);

        Path composeFile = getComposeFile();

        if (!Files.isRegularFile(composeFile)) {
            throw new IllegalStateException(
                    "Docker Compose模板不存在"
            );
        }

        if (!Files.isRegularFile(normalizedEnvFile)) {
            throw new IllegalStateException(
                    "实例环境变量文件不存在"
            );
        }

        List<String> command = new ArrayList<>();

        command.add(properties.getDockerExecutable());
        command.add("compose");
        command.add("-p");
        command.add(projectName);
        command.add("-f");
        command.add(composeFile.toString());
        command.add("--env-file");
        command.add(normalizedEnvFile.toString());

        return command;
    }

    /**
     * 获取标准化后的Compose模板路径。
     */
    private Path getComposeFile() {

        if (properties.getComposeFile() == null
                || properties.getComposeFile().isBlank()) {

            throw new IllegalStateException(
                    "Docker Compose模板路径未配置"
            );
        }

        return Paths.get(
                properties.getComposeFile()
        ).toAbsolutePath().normalize();
    }

    /**
     * 标准化环境变量文件路径。
     */
    private Path normalizeEnvFile(Path envFile) {

        if (envFile == null) {
            throw new IllegalArgumentException(
                    "实例环境变量文件不能为空"
            );
        }

        return envFile.toAbsolutePath().normalize();
    }

    /**
     * 执行系统命令并获取输出。
     */
    private String execute(List<String> command) {

        ProcessBuilder builder = new ProcessBuilder(command);

        builder.redirectErrorStream(true);

        try {

            Process process = builder.start();

            StringBuilder output = new StringBuilder();

            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(
                            process.getInputStream(),
                            StandardCharsets.UTF_8
                    ))) {

                String line;

                while ((line = reader.readLine()) != null) {

                    output.append(line)
                            .append(System.lineSeparator());
                }
            }

            boolean finished = process.waitFor(
                    180,
                    TimeUnit.SECONDS
            );

            if (!finished) {

                process.destroyForcibly();

                throw new IllegalStateException(
                        "Docker命令执行超时"
                );
            }

            int exitCode = process.exitValue();

            if (exitCode != 0) {

                throw new IllegalStateException(
                        "Docker命令执行失败，退出码："
                                + exitCode
                                + "，输出："
                                + output
                );
            }

            return output.toString();

        } catch (IOException e) {

            throw new IllegalStateException(
                    "无法执行Docker命令，请检查Docker Desktop是否运行："
                            + e.getMessage(),
                    e
            );

        } catch (InterruptedException e) {

            Thread.currentThread().interrupt();

            throw new IllegalStateException(
                    "Docker命令执行被中断",
                    e
            );
        }
    }

    /**
     * 校验Docker项目名称。
     */
    private void validateProjectName(String projectName) {

        if (projectName == null
                || !projectName.matches("lab_task_[0-9]+")) {

            throw new IllegalArgumentException(
                    "Docker项目名称不合法"
            );
        }
    }

    /**
     * 校验端口范围。
     */
    private void validatePort(int port) {

        Integer start = properties.getPortStart();
        Integer end = properties.getPortEnd();

        if (start == null
                || end == null
                || port < start
                || port > end) {

            throw new IllegalArgumentException(
                    "端口超出允许范围"
            );
        }
    }

    /**
     * 检查DVWA网页是否可以正常响应。
     */
    public boolean isHttpReachable(String url) {

        HttpURLConnection connection = null;

        try {

            connection = (HttpURLConnection)
                    new URL(url).openConnection();

            connection.setRequestMethod("GET");
            connection.setConnectTimeout(3000);
            connection.setReadTimeout(3000);
            connection.setInstanceFollowRedirects(true);

            int responseCode = connection.getResponseCode();

            return responseCode >= 200 && responseCode < 400;

        } catch (Exception e) {

            return false;

        } finally {

            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    /**
     * 等待DVWA网页可以正常响应。
     */
    public void waitForHttp(String url) {

        Integer timeout = properties.getStartTimeoutSeconds();

        if (timeout == null || timeout < 1) {
            timeout = 180;
        }

        long deadline = System.nanoTime()
                + TimeUnit.SECONDS.toNanos(timeout);

        while (System.nanoTime() < deadline) {

            if (isHttpReachable(url)) {
                return;
            }

            try {

                Thread.sleep(2000);

            } catch (InterruptedException e) {

                Thread.currentThread().interrupt();

                throw new IllegalStateException(
                        "等待DVWA网页启动时被中断",
                        e
                );
            }
        }

        throw new IllegalStateException(
                "DVWA网页启动超时，HTTP服务未能正常响应"
        );
    }
}