
/**
 * 当前实验及任务信息
 */
let currentExperiment = null;
let currentTask = null;
let currentLabSession = null;

/**
 * 靶场倒计时定时器
 */
let labCountdownTimer = null;

/**
 * 靶场时间相关状态
 */
let labExpiresAtTimestamp = null;
let labStartedAtTimestamp = null;

/**
 * 防止重复操作
 */
let labDestroying = false;
let labRenewing = false;

/**
 * HTML 转义
 */
function escapeHtml(value) {
    return String(value ?? "")
        .replace(/&/g, "&amp;")
        .replace(/</g, "&lt;")
        .replace(/>/g, "&gt;")
        .replace(/"/g, "&quot;")
        .replace(/'/g, "&#039;");
}

/**
 * 请求平台 API
 */
async function apiRequest(url, options = {}) {
    const response = await fetch(url, {
        credentials: "same-origin",
        ...options
    });

    if (response.status === 401) {
        window.location.href = "/login";
        throw new Error("登录状态已失效");
    }

    const result = await response.json();

    if (!response.ok || !result.success) {
        throw new Error(result.message || "请求失败");
    }

    return result.data;
}

/**
 * 显示提示信息
 */
function showMessage(message, isError = false) {
    const element = document.getElementById("message");

    element.textContent = message;
    element.style.color = isError ? "#dc2626" : "#15803d";
}

/**
 * 设置按钮状态
 */
function setButton(text, disabled = false) {
    const button = document.getElementById("claimButton");

    button.textContent = text;
    button.disabled = disabled;
}

/**
 * 设置靶场入口
 */
/**
 * 设置平台专属靶场入口
 */
function setLabLink(accessUrl) {
    const labLink = document.getElementById("labLink");

    if (!accessUrl || !currentTask || !currentTask.id) {
        labLink.hidden = true;
        labLink.removeAttribute("href");
        return;
    }

    const expectedPath = `/student/lab/${currentTask.id}`;

    // 只接受当前任务对应的平台代理地址
    if (accessUrl !== expectedPath) {
        labLink.hidden = true;
        labLink.removeAttribute("href");
        showMessage("靶场访问地址不合法，请重新启动靶场。", true);
        return;
    }

    labLink.href = expectedPath;
    labLink.target = "_blank";
    labLink.rel = "noopener noreferrer";
    labLink.textContent = "进入专属实验环境";
    labLink.hidden = false;
}

/**
 * 设置通用 URL 靶场入口。
 * 只允许管理员配置的 HTTP/HTTPS 地址，不在平台服务器端代理请求。
 */
function setGenericLabLink() {
    const link = document.getElementById("labLink");

    try {
        const base = new URL(currentExperiment.platformUrl);
        if (!["http:", "https:"].includes(base.protocol)
                || base.username || base.password) {
            throw new Error("靶场地址必须是有效的 HTTP/HTTPS 地址");
        }

        const relativePath = String(currentExperiment.lessonCode || "").trim();
        let decodedPath = relativePath;
        try {
            decodedPath = decodeURIComponent(relativePath);
        } catch {
            throw new Error("实验相对路径编码不合法");
        }

        if (decodedPath.includes("..")
                || decodedPath.includes("\\")
                || /[?#]/.test(decodedPath)
                || /^(https?:)?\/\//i.test(decodedPath)
                || decodedPath.startsWith("//")) {
            throw new Error("实验相对路径不合法");
        }

        if (!base.pathname.endsWith("/")) {
            base.pathname += "/";
        }

        const target = relativePath
            ? new URL(relativePath.replace(/^\/+/, ""), base)
            : base;

        link.href = target.toString();
        link.target = "_blank";
        link.rel = "noopener noreferrer";
        link.textContent = "进入实验靶场";
        link.hidden = false;
    } catch (error) {
        link.hidden = true;
        link.removeAttribute("href");
        showMessage(error.message || "通用靶场地址无效，请联系管理员", true);
    }
}

/**
 * 渲染当前任务状态
 */
function renderTaskState() {
    const description = document.getElementById("taskDescription");

    setLabLink(null);

    if (!currentTask) {
        description.textContent =
            "领取实验任务后，即可开始实验并进入对应的靶场环境。";

        setButton("领取实验");
        return;
    }

    switch (currentTask.status) {
        case "CLAIMED":
            description.textContent =
                "你已经领取该实验，可以开始实验。";

            setButton("开始实验");
            break;

        case "IN_PROGRESS":
            if (!currentExperiment?.labConfigId && String(currentExperiment?.platformType || "").toUpperCase() === "DVWA") {
                description.textContent =
                    "实验正在进行中。点击下方按钮启动或进入专属 DVWA 靶场。";
                setButton("启动 / 进入 DVWA 靶场");
            } else {
                description.textContent =
                    "实验正在进行中。点击下方按钮查看通用靶场入口。";
                setButton("进入实验靶场");
            }
            break;

        case "SUBMITTED":
            description.textContent =
                "实验报告已经提交，请等待教师审核。";

            setButton("等待教师审核", true);
            break;

        case "COMPLETED":
            description.textContent =
                "该实验任务已经完成。";

            setButton("任务已完成", true);
            break;

        default:
            description.textContent =
                "当前任务状态暂不支持操作。";

            setButton("暂不可操作", true);
    }
}

/**
 * 加载实验详情
 */
async function loadExperimentDetail() {
    const message = document.getElementById("message");

    try {
        currentExperiment = await apiRequest(
            `/api/experiments/${encodeURIComponent(experimentId)}`
        );

        document.getElementById("experimentName").textContent =
            currentExperiment.name || "未命名实验";

        document.getElementById("experimentDescription").textContent =
            currentExperiment.description || "暂无实验介绍";

        document.getElementById("experimentDifficulty").textContent =
            `难度：${currentExperiment.difficulty || "未设置"}`;

        document.getElementById("experimentPlatform").textContent =
            `实验平台：${currentExperiment.platformType || "未设置"}`;

        document.getElementById("experimentId").textContent =
            `实验编号：${currentExperiment.id}`;

        document.getElementById("experimentTarget").textContent =
            currentExperiment.target || "暂无实验目标";

        document.getElementById("experimentSteps").textContent =
            currentExperiment.steps || "暂无实验步骤";

        await loadMyTask();

    } catch (error) {
        console.error("加载实验详情失败：", error);

        message.textContent = error.message;

        document.getElementById("experimentName").textContent =
            "实验信息加载失败";

        document.getElementById("experimentDescription").textContent =
            "请返回学生工作台后重试。";

        setButton("暂不可操作", true);
    }
}

/**
 * 查询当前学生是否已经领取该实验
 */
async function loadMyTask() {
    try {
        const data = await apiRequest(
            "/api/tasks?pageNum=1&pageSize=100"
        );

        const records = data.records || [];

        currentTask = records.find(item =>
            Number(item.experimentId) === Number(experimentId)
        ) || null;

        renderTaskState();

        if (
            currentTask &&
            currentTask.status === "IN_PROGRESS" &&
            !currentExperiment.labConfigId &&
            String(currentExperiment.platformType || "").toUpperCase() === "DVWA"
        ) {
            await loadExistingLabSession();
        } else {
            hideLabLifecycle();
        }

    } catch (error) {
        console.error("查询任务状态失败：", error);

        showMessage(error.message, true);
        setButton("暂时无法查询任务", true);
    }
}

/**
 * 查询已有的DVWA实例
 */
async function loadExistingLabSession() {
    try {
        currentLabSession = await apiRequest(
            `/api/labs/tasks/${encodeURIComponent(currentTask.id)}`
        );

        if (
            currentLabSession &&
            currentLabSession.status === "RUNNING"
        ) {
            setLabLink(currentLabSession.accessUrl);
            renderLabLifecycle(currentLabSession);

        } else if (
            currentLabSession &&
            currentLabSession.status === "EXPIRED"
        ) {
            setLabLink(null);
            renderDestroyedLifecycle();

        } else {
            setLabLink(null);
            hideLabLifecycle();
        }

    } catch (error) {
        currentLabSession = null;
        setLabLink(null);
        hideLabLifecycle();

        console.info(
            "当前任务尚无可复用的DVWA实例：",
            error.message
        );
    }
}

/**
 * 隐藏靶场生命周期区域
 */
function hideLabLifecycle() {
    const card = document.getElementById("labLifecycleCard");

    card.classList.remove("visible", "warning", "expired");

    stopLabCountdown();

    labExpiresAtTimestamp = null;
    labStartedAtTimestamp = null;

    document.getElementById("renewLabButton").hidden = false;
    document.getElementById("destroyLabButton").hidden = false;
}

/**
 * 解析后端返回的时间
 */
function parseLabDate(value) {
    if (!value) {
        return null;
    }

    // 兼容 LocalDateTime 的常见返回格式
    const normalizedValue = String(value).includes(" ")
        ? String(value).replace(" ", "T")
        : value;

    const timestamp = new Date(normalizedValue).getTime();

    return Number.isNaN(timestamp) ? null : timestamp;
}

/**
 * 格式化日期时间
 */
function formatLabDate(timestamp) {
    if (!timestamp) {
        return "--";
    }

    return new Date(timestamp).toLocaleString("zh-CN", {
        year: "numeric",
        month: "2-digit",
        day: "2-digit",
        hour: "2-digit",
        minute: "2-digit",
        second: "2-digit",
        hour12: false
    });
}

/**
 * 格式化剩余时间
 */
function formatRemainingTime(milliseconds) {
    if (milliseconds <= 0) {
        return "00:00:00";
    }

    const totalSeconds = Math.floor(milliseconds / 1000);

    const hours = Math.floor(totalSeconds / 3600);
    const minutes = Math.floor((totalSeconds % 3600) / 60);
    const seconds = totalSeconds % 60;

    return [
        String(hours).padStart(2, "0"),
        String(minutes).padStart(2, "0"),
        String(seconds).padStart(2, "0")
    ].join(":");
}

/**
 * 停止倒计时
 */
function stopLabCountdown() {
    if (labCountdownTimer !== null) {
        clearInterval(labCountdownTimer);
        labCountdownTimer = null;
    }
}

/**
 * 更新倒计时显示
 */
function updateLabCountdown() {
    if (!labExpiresAtTimestamp) {
        return;
    }

    const now = Date.now();
    const remaining = labExpiresAtTimestamp - now;

    const card = document.getElementById("labLifecycleCard");
    const countdown = document.getElementById("labCountdown");
    const status = document.getElementById("lifecycleStatus");
    const message = document.getElementById("lifecycleMessage");
    const renewButton = document.getElementById("renewLabButton");
    const renewHint = document.getElementById("renewHint");

    const isExpired = remaining <= 0;
    const isWarning = remaining > 0 && remaining <= 10 * 60 * 1000;

    countdown.textContent = formatRemainingTime(remaining);

    card.classList.toggle("warning", isWarning);
    card.classList.toggle("expired", isExpired);

    countdown.classList.toggle("warning", isWarning);
    countdown.classList.toggle("expired", isExpired);

    status.classList.remove("warning", "expired");

    if (isExpired) {
        status.textContent = "靶场已到期";
        status.classList.add("expired");

        message.textContent =
            "靶场实例已达到有效期，系统将根据服务端生命周期管理机制进行回收。请勿继续使用该实例。";

        message.className = "lifecycle-message error";

        renewButton.disabled = true;
        renewHint.textContent =
            "实例已到期，不能续期。请重新启动实验以创建新的靶场实例。";

        return;
    }

    if (isWarning) {
        status.textContent = "即将到期";
        status.classList.add("warning");

        message.textContent =
            "注意：靶场剩余时间不足 10 分钟，请及时完成实验或续期，避免实验环境到期回收。";

        message.className = "lifecycle-message warning";
    } else {
        status.textContent = "靶场运行中";

        message.textContent =
            "靶场实例正在运行，请在有效时间内完成实验。";

        message.className = "lifecycle-message";
    }

    const maximumLifetime = labStartedAtTimestamp
        ? labStartedAtTimestamp + 4 * 60 * 60 * 1000
        : null;

    const reachedMaximum = maximumLifetime !== null &&
        labExpiresAtTimestamp >= maximumLifetime;

    if (reachedMaximum) {
        renewButton.disabled = true;

        renewHint.textContent =
            "已达到最长使用时间 4 小时，无法继续续期。";

    } else {
        renewButton.disabled = false;

        renewHint.textContent =
            "每次续期 1 小时，累计最长使用时间为 4 小时。";
    }
}

/**
 * 渲染靶场生命周期
 */
function renderLabLifecycle(session) {
    const card = document.getElementById("labLifecycleCard");

    if (!session || session.status !== "RUNNING") {
        hideLabLifecycle();
        return;
    }

    const expiresAt = parseLabDate(session.expiresAt);
    const startedAt = parseLabDate(session.startedAt);

    if (!expiresAt) {
        hideLabLifecycle();

        console.warn(
            "靶场实例没有有效的到期时间字段：",
            session
        );

        return;
    }

    currentLabSession = session;

    labExpiresAtTimestamp = expiresAt;
    labStartedAtTimestamp = startedAt;

    document.getElementById("labExpiresAt").textContent =
        formatLabDate(expiresAt);

    document.getElementById("renewLabButton").hidden = false;
    document.getElementById("destroyLabButton").hidden = false;

    card.classList.add("visible");

    stopLabCountdown();

    updateLabCountdown();

    labCountdownTimer = setInterval(
        updateLabCountdown,
        1000
    );
}

/**
 * 渲染已销毁状态
 */
function renderDestroyedLifecycle() {
    const card = document.getElementById("labLifecycleCard");

    stopLabCountdown();

    labExpiresAtTimestamp = null;
    labStartedAtTimestamp = null;

    card.classList.remove("warning");
    card.classList.add("visible", "expired");

    document.getElementById("lifecycleStatus").textContent =
        "环境已销毁";

    document.getElementById("lifecycleStatus")
        .className = "lifecycle-status expired";

    document.getElementById("labCountdown").textContent =
        "已销毁";

    document.getElementById("labCountdown")
        .className = "countdown expired";

    document.getElementById("labExpiresAt").textContent =
        "--";

    document.getElementById("lifecycleMessage").textContent =
        "当前实验靶场已经销毁，容器、网络和专属数据卷已删除。你可以重新启动实验，系统会创建一个全新的DVWA环境。";

    document.getElementById("lifecycleMessage")
        .className = "lifecycle-message error";

    document.getElementById("renewLabButton").hidden = true;
    document.getElementById("destroyLabButton").hidden = true;

    document.getElementById("renewHint").textContent =
        "当前实例已销毁，无法续期。";

    document.getElementById("destroyHint").textContent =
        "重新启动实验即可创建新环境。";
}

/**
 * 续期DVWA靶场
 */
async function renewDvwaLab() {
    if (!currentTask || !currentTask.id) {
        showMessage("无法获取当前实验任务，请刷新页面后重试。", true);
        return;
    }

    if (
        !currentLabSession ||
        currentLabSession.status !== "RUNNING"
    ) {
        showMessage("当前没有可续期的运行中靶场实例。", true);
        return;
    }

    if (
        !labExpiresAtTimestamp ||
        labExpiresAtTimestamp <= Date.now()
    ) {
        showMessage("靶场已经到期，不能续期。请重新启动实验。", true);
        return;
    }

    const button = document.getElementById("renewLabButton");

    if (button.disabled || labRenewing || labDestroying) {
        return;
    }

    labRenewing = true;
    button.disabled = true;
    button.textContent = "正在续期...";

    try {
        const renewedSession = await apiRequest(
            `/api/labs/tasks/${encodeURIComponent(currentTask.id)}/renew`,
            {
                method: "POST"
            }
        );

        if (
            !renewedSession ||
            renewedSession.status !== "RUNNING" ||
            !renewedSession.expiresAt
        ) {
            throw new Error("续期接口返回的数据不完整，请刷新页面重新查询。");
        }

        currentLabSession = renewedSession;

        renderLabLifecycle(renewedSession);

        showMessage("靶场续期成功，已延长 1 小时（受 4 小时总时长上限限制）。");

    } catch (error) {
        console.error("靶场续期失败：", error);

        showMessage(error.message || "靶场续期失败，请稍后重试。", true);

        await loadExistingLabSession();

    } finally {
        labRenewing = false;
        button.textContent = "续期 1 小时";

        if (labExpiresAtTimestamp) {
            updateLabCountdown();
        }
    }
}

/**
 * 手动销毁DVWA靶场
 */
async function destroyDvwaLab() {
    if (!currentTask || !currentTask.id) {
        showMessage("无法获取当前实验任务，请刷新页面后重试。", true);
        return;
    }

    if (
        !currentLabSession ||
        currentLabSession.status !== "RUNNING"
    ) {
        showMessage("当前没有可以销毁的运行中靶场实例。", true);
        return;
    }

    if (labDestroying || labRenewing) {
        return;
    }

    const confirmed = window.confirm(
        "确定要销毁当前实验环境吗？\n\n" +
        "销毁操作将删除：\n" +
        "1. 当前任务对应的DVWA容器；\n" +
        "2. 当前实例专属Docker网络；\n" +
        "3. 当前实例专属数据库数据卷。\n\n" +
        "销毁后实验环境中的数据无法恢复。\n" +
        "其他任务和其他学生的实验环境不会受到影响。\n\n" +
        "是否继续？"
    );

    if (!confirmed) {
        return;
    }

    const button = document.getElementById("destroyLabButton");
    const renewButton = document.getElementById("renewLabButton");

    labDestroying = true;

    button.disabled = true;
    renewButton.disabled = true;

    button.textContent = "正在销毁环境...";

    try {
        const destroyedSession = await apiRequest(
            `/api/labs/tasks/${encodeURIComponent(currentTask.id)}/destroy`,
            {
                method: "POST"
            }
        );

        if (
            !destroyedSession ||
            destroyedSession.status !== "EXPIRED"
        ) {
            throw new Error(
                "销毁接口返回的数据异常，请刷新页面重新查询实例状态。"
            );
        }

        currentLabSession = destroyedSession;

        setLabLink(null);

        renderDestroyedLifecycle();

        showMessage(
            "靶场环境已经成功销毁，容器、网络和专属数据卷已删除。你可以重新启动实验。"
        );

    } catch (error) {
        console.error("手动销毁靶场失败：", error);

        showMessage(
            error.message || "靶场销毁失败，请检查Docker服务后重试。",
            true
        );

        // 失败后重新查询服务端状态，不擅自显示销毁成功
        await loadExistingLabSession();

    } finally {
        labDestroying = false;

        button.disabled = false;
        button.textContent = "手动销毁环境";

        if (labExpiresAtTimestamp) {
            updateLabCountdown();
        }
    }
}

/**
 * 领取实验
 */
async function claimExperiment() {
    const button = document.getElementById("claimButton");

    button.disabled = true;
    button.textContent = "正在领取...";

    try {
        currentTask = await apiRequest(
            `/api/tasks/${encodeURIComponent(experimentId)}/claim`,
            {
                method: "POST"
            }
        );

        if (!currentTask || !currentTask.id) {
            throw new Error("领取成功，但没有获取到任务编号");
        }

        showMessage("实验任务领取成功！");
        renderTaskState();

    } catch (error) {
        showMessage(error.message, true);
        await loadMyTask();
    }
}

/**
 * 开始实验
 */
async function startExperiment() {
    if (!currentTask || !currentTask.id) {
        showMessage("请先领取实验任务", true);
        return;
    }

    setButton("正在开始实验...", true);

    try {
        currentTask = await apiRequest(
            `/api/tasks/${encodeURIComponent(currentTask.id)}/start`,
            {
                method: "PUT"
            }
        );

        showMessage("实验已经开始，可以进入对应靶场了！");
        renderTaskState();

    } catch (error) {
        showMessage(error.message, true);
        await loadMyTask();
    }
}

/**
 * 启动或复用DVWA实例
 */
async function startDvwaLab() {
    if (!currentTask || !currentTask.id) {
        showMessage("请先领取并开始实验", true);
        return;
    }

    if (currentTask.status !== "IN_PROGRESS") {
        showMessage("请先开始实验，再进入靶场", true);
        return;
    }

    if (currentExperiment.labConfigId || String(currentExperiment.platformType || "").toUpperCase() !== "DVWA") {
        // 通用 URL 靶场不创建 DVWA 容器会话，直接显示受配置约束的外部入口。
        setGenericLabLink();
        setButton("进入实验靶场");
        showMessage("通用靶场入口已准备就绪。平台不会自动检测外部靶场的实验完成情况。");
        return;
    }

    setButton("正在启动 DVWA，请稍候...", true);
    setLabLink(null);

    try {
        currentLabSession = await apiRequest(
            `/api/labs/tasks/${encodeURIComponent(currentTask.id)}/start`,
            {
                method: "POST"
            }
        );

        if (
            !currentLabSession ||
            currentLabSession.status !== "RUNNING" ||
            !currentLabSession.accessUrl
        ) {
            throw new Error(
                "靶场启动请求已返回，但实例尚未处于可用状态"
            );
        }

        setLabLink(currentLabSession.accessUrl);

        renderLabLifecycle(currentLabSession);

        showMessage(
            "DVWA靶场启动成功！点击“进入DVWA实验环境”即可开始实验。"
        );

        setButton("重新检查 / 进入DVWA靶场");

    } catch (error) {
        console.error("启动DVWA失败：", error);

        showMessage(error.message, true);
        setButton("重新启动DVWA靶场");
    }
}

/**
 * 领取、开始和启动靶场按钮事件
 */
document.getElementById("claimButton")
    .addEventListener("click", async function () {

        if (!currentTask) {
            await claimExperiment();
            return;
        }

        if (currentTask.status === "CLAIMED") {
            await startExperiment();
            return;
        }

        if (currentTask.status === "IN_PROGRESS") {
            await startDvwaLab();
        }
    });

/**
 * 续期按钮事件
 */
document.getElementById("renewLabButton")
    .addEventListener("click", renewDvwaLab);

/**
 * 手动销毁按钮事件
 */
document.getElementById("destroyLabButton")
    .addEventListener("click", destroyDvwaLab);

/**
 * 页面初始化
 */
document.addEventListener("DOMContentLoaded", function () {
    loadExperimentDetail();
});

/**
 * 离开页面时清理定时器
 */
window.addEventListener("beforeunload", function () {
    stopLabCountdown();
});
