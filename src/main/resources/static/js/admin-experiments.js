
const API_BASE = "/api/admin/experiments";
const CATEGORY_API = "/api/categories";

let currentPage = 1;
let pageSize = 10;
let totalPages = 1;
let totalRecords = 0;
let categories = [];
let labConfigs = [];

// DVWA 当前支持的模块
const DVWA_MODULES = [
    "api",
    "authbypass",
    "bac",
    "brute",
    "captcha",
    "cryptography",
    "csp",
    "csrf",
    "exec",
    "fi",
    "javascript",
    "open_redirect",
    "sqli",
    "sqli_blind",
    "upload",
    "weak_id",
    "xss_d",
    "xss_r",
    "xss_s"
];

const CUSTOM_MODULE = "CUSTOM";

const $ = id => document.getElementById(id);

/**
 * HTML 转义，避免将用户输入直接作为 HTML 插入页面
 */
function escapeHtml(value) {
    return String(value ?? "").replace(/[&<>"']/g, char => ({
        "&": "&amp;",
        "<": "&lt;",
        ">": "&gt;",
        '"': "&quot;",
        "'": "&#39;"
    })[char]);
}

/**
 * 消息提示
 */
function showToast(message) {
    const toast = $("toast");

    toast.textContent = message;
    toast.classList.add("show");

    setTimeout(() => {
        toast.classList.remove("show");
    }, 2600);
}

/**
 * 统一请求 JSON 接口
 */
async function requestJson(url, options = {}) {
    const response = await fetch(url, {
        credentials: "same-origin",
        ...options,
        headers: {
            "Content-Type": "application/json",
            ...(options.headers || {})
        }
    });

    let result;

    try {
        result = await response.json();
    } catch {
        throw new Error("服务器返回的数据格式不正确");
    }

    if (!response.ok || result.success === false) {
        throw new Error(
            result.message || `请求失败：${response.status}`
        );
    }

    return result.data;
}

/**
 * 难度文字转换
 */
function difficultyText(value) {
    const map = {
        BEGINNER: "入门",
        INTERMEDIATE: "中级",
        ADVANCED: "高级"
    };

    return map[value] || value || "--";
}

/**
 * 日期格式化
 */
function formatDate(value) {
    if (!value) return "--";

    if (Array.isArray(value)) {
        const [year, month, day, hour = 0, minute = 0] = value;

        return `${year}-${String(month).padStart(2, "0")}-${String(day).padStart(2, "0")} ${String(hour).padStart(2, "0")}:${String(minute).padStart(2, "0")}`;
    }

    return String(value).replace("T", " ").substring(0, 16);
}

/* =====================================================
   DVWA 模块与实验路径处理
   ===================================================== */

/**
 * 根据模块自动生成 DVWA 相对路径
 *
 * 例如：
 * sqli  -> vulnerabilities/sqli/
 * xss_r -> vulnerabilities/xss_r/
 */
function getModulePath(moduleName) {
    if (!moduleName || moduleName === CUSTOM_MODULE) {
        return "";
    }

    if (!DVWA_MODULES.includes(moduleName)) {
        return "";
    }

    return `vulnerabilities/${moduleName}/`;
}

/**
 * 规范化实验路径
 */
function normalizeLessonPath(path) {
    return String(path ?? "")
        .trim()
        .replace(/\\/g, "/")
        .replace(/^\/+/, "");
}

/**
 * 检查自定义路径是否合法
 *
 * 只允许 vulnerabilities 目录下的相对路径
 */
function validateCustomLessonPath(path) {
    const normalized = normalizeLessonPath(path);

    if (!normalized) {
        throw new Error("请输入自定义 DVWA 实验路径");
    }

    if (/^(https?:)?\/\//i.test(normalized)) {
        throw new Error("实验路径不能填写完整网址");
    }

    if (normalized.includes("..")) {
        throw new Error("实验路径不能包含目录跳转符号");
    }

    if (/[?#]/.test(normalized)) {
        throw new Error("实验路径不能包含查询参数或锚点");
    }

    if (!/^vulnerabilities\/[a-zA-Z0-9_-]+\/?$/.test(normalized)) {
        throw new Error(
            "路径格式不正确，例如：vulnerabilities/sqli/"
        );
    }

    return normalized.endsWith("/")
        ? normalized
        : `${normalized}/`;
}

/**
 * 根据下拉框选择更新路径输入框
 */
function updateLessonPathByModule() {
    const moduleName = $("dvwaModule").value;
    const lessonCode = $("lessonCode");
    const customInput = $("customLessonCode");
    const advancedSettings = $("advancedPathSettings");

    if (moduleName === CUSTOM_MODULE) {
        lessonCode.readOnly = true;
        customInput.disabled = false;

        lessonCode.value = normalizeLessonPath(customInput.value);

        if (advancedSettings) {
            advancedSettings.open = true;
        }

        return;
    }

    customInput.disabled = true;

    if (moduleName) {
        lessonCode.readOnly = true;
        lessonCode.value = getModulePath(moduleName);
    } else {
        lessonCode.readOnly = true;
        lessonCode.value = "";
    }
}

/**
 * 编辑已有实验时，根据 lessonCode 回显模块
 *
 * 能识别：
 * vulnerabilities/sqli/
 * /vulnerabilities/sqli/
 * vulnerabilities/sqli
 *
 * 无法识别的路径作为自定义路径处理。
 */
function restoreModuleSelection(lessonCodeValue) {
    const normalized = normalizeLessonPath(lessonCodeValue);

    const moduleSelect = $("dvwaModule");
    const customInput = $("customLessonCode");
    const lessonCode = $("lessonCode");
    const advancedSettings = $("advancedPathSettings");

    lessonCode.value = normalized;

    if (!normalized) {
        moduleSelect.value = "";
        customInput.value = "";
        customInput.disabled = true;
        lessonCode.readOnly = true;

        if (advancedSettings) {
            advancedSettings.open = false;
        }

        return;
    }

    const match = normalized.match(
        /^vulnerabilities\/([a-zA-Z0-9_-]+)\/?$/
    );

    if (match && DVWA_MODULES.includes(match[1])) {
        moduleSelect.value = match[1];
        customInput.value = "";
        customInput.disabled = true;
        lessonCode.value = getModulePath(match[1]);
        lessonCode.readOnly = true;

        if (advancedSettings) {
            advancedSettings.open = false;
        }

        return;
    }

    moduleSelect.value = CUSTOM_MODULE;
    customInput.value = normalized;
    customInput.disabled = false;
    lessonCode.readOnly = true;

    if (advancedSettings) {
        advancedSettings.open = true;
    }
}

/**
 * 获取最终提交的 DVWA 实验路径
 */
function getSelectedLessonPath() {
    const moduleName = $("dvwaModule").value;

    if (!moduleName) {
        throw new Error("请选择 DVWA 漏洞模块");
    }

    if (moduleName === CUSTOM_MODULE) {
        const path = validateCustomLessonPath(
            $("customLessonCode").value
        );

        $("lessonCode").value = path;

        return path;
    }

    const path = getModulePath(moduleName);

    if (!path) {
        throw new Error("请选择有效的 DVWA 漏洞模块");
    }

    $("lessonCode").value = path;

    return path;
}

/* =====================================================
   通用靶场配置
   ===================================================== */

async function loadLabConfigs() {
    const select = $("labConfigId");
    select.innerHTML = '<option value="">请选择已启用的靶场</option>';

    // 即使通用配置接口暂时不可用，也保留原有 DVWA 实验发布入口。
    const legacyOption = document.createElement("option");
    legacyOption.value = "LEGACY_DVWA";
    legacyOption.textContent = "DVWA（旧版专属实例管理）";
    select.appendChild(legacyOption);

    const data = await requestJson(
        "/api/admin/generic-labs/configs?pageNum=1&pageSize=100"
    );

    const records = Array.isArray(data?.records) ? data.records : [];
    labConfigs = records.filter(item =>
        item.status === "ENABLED" && item.accessMode === "URL"
    );

    labConfigs.forEach(config => {
        const option = document.createElement("option");
        option.value = String(config.id);
        option.textContent = `${config.name}（${config.labType}）`;
        select.appendChild(option);
    });
}

function updateLabConfigFields() {
    const selected = $("labConfigId").value;
    const legacy = selected === "LEGACY_DVWA";

    $("legacyDvwaFields").hidden = !legacy;
    $("genericLabFields").hidden = !selected || legacy;
    $("platformType").value = legacy ? "DVWA" : "";

    $("dvwaModule").required = legacy;
    $("platformUrl").required = legacy;
}

function validateGenericLessonPath(path) {
    const value = String(path || "").trim();

    if (!value) return "";

    let decoded = value;
    try {
        decoded = decodeURIComponent(value);
    } catch {
        throw new Error("通用靶场实验路径编码不正确");
    }

    if (/^(https?:)?\/\//i.test(decoded)
            || decoded.includes("..")
            || decoded.includes("\\")
            || /[?#]/.test(decoded)
            || decoded.startsWith("//")) {
        throw new Error("通用靶场实验路径必须是安全的相对路径，不能包含域名、目录跳转、查询参数或锚点");
    }

    return value.replace(/^\/+/, "");
}

/* =====================================================
   分类管理
   ===================================================== */

/**
 * 加载实验分类
 */
async function loadCategories() {
    const data = await requestJson(CATEGORY_API);

    categories = Array.isArray(data) ? data : [];

    // 实验管理只允许选择实验类型分类
    const experimentCategories = categories.filter(item =>
        item.type === "EXPERIMENT"
    );

    const filter = $("categoryFilter");
    const formSelect = $("categoryId");

    filter.innerHTML = '<option value="">全部分类</option>';

    formSelect.innerHTML =
        '<option value="">请选择实验分类</option>';

    experimentCategories.forEach(item => {
        const option1 = document.createElement("option");

        option1.value = item.id;
        option1.textContent = item.name;

        filter.appendChild(option1);

        const option2 = document.createElement("option");

        option2.value = item.id;
        option2.textContent = item.name;

        formSelect.appendChild(option2);
    });
}

/**
 * 获取分类名称
 */
function getCategoryName(categoryId) {
    const item = categories.find(category =>
        String(category.id) === String(categoryId)
    );

    return item
        ? item.name
        : `分类 ${categoryId ?? "--"}`;
}

/* =====================================================
   实验统计
   ===================================================== */

/**
 * 加载实验统计数据
 */
async function loadStatistics() {
    try {
        const [all, enabled, disabled] = await Promise.all([
            requestJson(`${API_BASE}?pageNum=1&pageSize=1`),
            requestJson(`${API_BASE}?pageNum=1&pageSize=1&status=1`),
            requestJson(`${API_BASE}?pageNum=1&pageSize=1&status=0`)
        ]);

        $("totalCount").textContent = all.total ?? 0;
        $("enabledCount").textContent = enabled.total ?? 0;
        $("disabledCount").textContent = disabled.total ?? 0;

    } catch (error) {
        console.error("实验统计加载失败：", error);

        $("totalCount").textContent = "--";
        $("enabledCount").textContent = "--";
        $("disabledCount").textContent = "--";
    }
}

/* =====================================================
   实验列表与分页
   ===================================================== */

/**
 * 构建查询参数
 */
function buildQuery() {
    const params = new URLSearchParams();

    params.set("pageNum", currentPage);
    params.set("pageSize", pageSize);

    const keyword = $("keyword").value.trim();
    const categoryId = $("categoryFilter").value;
    const difficulty = $("difficultyFilter").value;
    const status = $("statusFilter").value;

    if (keyword) {
        params.set("keyword", keyword);
    }

    if (categoryId) {
        params.set("categoryId", categoryId);
    }

    if (difficulty) {
        params.set("difficulty", difficulty);
    }

    if (status !== "") {
        params.set("status", status);
    }

    return params.toString();
}

/**
 * 加载实验列表
 */
async function loadExperiments() {
    const tbody = $("experimentTable");

    tbody.innerHTML =
        '<tr><td colspan="8" class="empty">正在加载...</td></tr>';

    try {
        const data = await requestJson(
            `${API_BASE}?${buildQuery()}`
        );

        const records = data.records || [];

        totalRecords = data.total || 0;

        totalPages = Math.max(
            1,
            Number(data.totalPages || 1)
        );

        currentPage = Number(data.pageNum || currentPage);

        renderTable(records);

        $("pageInfo").textContent =
            `共 ${totalRecords} 条记录`;

        $("currentPage").textContent =
            `${currentPage} / ${totalPages}`;

        $("prevPage").disabled = currentPage <= 1;
        $("nextPage").disabled = currentPage >= totalPages;

    } catch (error) {
        tbody.innerHTML = `
            <tr>
                <td colspan="8" class="empty">
                    ${escapeHtml(error.message)}
                </td>
            </tr>
        `;

        showToast(error.message);
    }
}

/**
 * 渲染实验列表
 */
function renderTable(records) {
    const tbody = $("experimentTable");

    if (!records.length) {
        tbody.innerHTML =
            '<tr><td colspan="8" class="empty">暂无实验资源</td></tr>';

        return;
    }

    tbody.innerHTML = records.map(item => `
        <tr>
            <td>${escapeHtml(item.id)}</td>

            <td>${escapeHtml(item.name)}</td>

            <td>${escapeHtml(getCategoryName(item.categoryId))}</td>

            <td>
                <span class="difficulty">
                    ${escapeHtml(difficultyText(item.difficulty))}
                </span>
            </td>

            <td>${escapeHtml(item.platformType || "--")}</td>

            <td>
                <span class="status ${Number(item.status) === 1 ? "enabled" : "disabled"}">
                    ${Number(item.status) === 1 ? "启用" : "停用"}
                </span>
            </td>

            <td>
                ${escapeHtml(formatDate(item.updatedAt || item.createdAt))}
            </td>

            <td>
                <div class="action-group">
                    <button
                        type="button"
                        class="action-btn"
                        data-action="edit"
                        data-id="${escapeHtml(item.id)}"
                    >
                        编辑
                    </button>

                    <button
                        type="button"
                        class="action-btn delete"
                        data-action="delete"
                        data-id="${escapeHtml(item.id)}"
                    >
                        删除
                    </button>
                </div>
            </td>
        </tr>
    `).join("");
}

/* =====================================================
   新增与编辑弹窗
   ===================================================== */

/**
 * 打开弹窗
 */
function openModal(title) {
    $("modalTitle").textContent = title;
    $("experimentModal").classList.add("show");
}

/**
 * 关闭弹窗
 */
function closeModal() {
    $("experimentModal").classList.remove("show");
}

/**
 * 重置表单
 */
function resetForm() {
    $("experimentForm").reset();

    $("experimentId").value = "";

    $("platformType").value = "";
    $("labConfigId").value = "";
    $("genericLessonPath").value = "";
    updateLabConfigFields();

    $("difficulty").value = "BEGINNER";
    $("status").value = "1";

    $("dvwaModule").value = "";
    $("lessonCode").value = "";
    $("customLessonCode").value = "";

    $("lessonCode").readOnly = true;
    $("customLessonCode").disabled = true;

    $("advancedPathSettings").open = false;
}

/**
 * 打开新增实验弹窗
 */
function openAddModal() {
    resetForm();

    openModal("新增实验");
}

/**
 * 打开编辑实验弹窗
 */
async function openEditModal(id) {
    try {
        const item = await requestJson(`${API_BASE}/${id}`);

        if (!item) {
            throw new Error("未找到该实验");
        }

        resetForm();

        $("experimentId").value = item.id ?? "";

        $("name").value = item.name ?? "";

        $("categoryId").value = item.categoryId ?? "";

        $("difficulty").value =
            item.difficulty ?? "BEGINNER";

        if (item.labConfigId) {
            $("labConfigId").value = String(item.labConfigId);
            $("genericLessonPath").value = item.lessonCode ?? "";
        } else if (String(item.platformType || "").toUpperCase() === "DVWA") {
            $("labConfigId").value = "LEGACY_DVWA";
        }
        updateLabConfigFields();

        $("target").value = item.target ?? "";

        $("description").value = item.description ?? "";

        $("steps").value = item.steps ?? "";

        $("platformUrl").value = item.platformUrl ?? "";

        $("status").value = String(item.status ?? 1);

        if ($( "labConfigId" ).value === "LEGACY_DVWA") {
            restoreModuleSelection(item.lessonCode ?? "");
        }

        openModal("编辑实验");

    } catch (error) {
        showToast(error.message);
    }
}

/* =====================================================
   表单数据与保存
   ===================================================== */

/**
 * 获取表单数据
 */
function getFormData() {
    const name = $("name").value.trim();

    const categoryId = $("categoryId").value;

    if (!name) {
        throw new Error("请填写实验名称");
    }

    if (!categoryId) {
        throw new Error("请选择实验分类");
    }

    const selectedLab = $("labConfigId").value;

    if (!selectedLab) {
        throw new Error("请选择实验靶场");
    }

    let payload = {
        categoryId: Number(categoryId),
        name,
        difficulty: $("difficulty").value,
        target: $("target").value.trim(),
        description: $("description").value.trim(),
        steps: $("steps").value.trim(),
        status: Number($("status").value)
    };

    if (selectedLab === "LEGACY_DVWA") {
        const platformUrl = $("platformUrl").value.trim();
        if (!platformUrl) {
            throw new Error("请填写 DVWA 靶场地址");
        }

        payload.platformType = "DVWA";
        payload.platformUrl = platformUrl;
        payload.lessonCode = getSelectedLessonPath();
        payload.labConfigId = null;
    } else {
        const config = labConfigs.find(item =>
            String(item.id) === String(selectedLab)
        );

        if (!config) {
            throw new Error("所选靶场配置不存在或未启用，请刷新配置列表");
        }

        payload.labConfigId = Number(config.id);
        payload.lessonCode = validateGenericLessonPath(
            $("genericLessonPath").value
        );
    }

    return payload;
}

/**
 * 保存实验
 */
async function saveExperiment(event) {
    event.preventDefault();

    const id = $("experimentId").value;

    const saveBtn = $("saveBtn");

    try {
        const payload = getFormData();

        saveBtn.disabled = true;
        saveBtn.textContent = "正在保存...";

        if (id) {
            await requestJson(`${API_BASE}/${id}`, {
                method: "PUT",
                body: JSON.stringify(payload)
            });

            showToast("实验修改成功");

        } else {
            await requestJson(API_BASE, {
                method: "POST",
                body: JSON.stringify(payload)
            });

            showToast("实验新增成功");
        }

        closeModal();

        await Promise.all([
            loadExperiments(),
            loadStatistics()
        ]);

    } catch (error) {
        showToast(error.message);

    } finally {
        saveBtn.disabled = false;
        saveBtn.textContent = "保存实验";
    }
}

/* =====================================================
   删除实验
   ===================================================== */

/**
 * 删除实验
 */
async function deleteExperiment(id) {
    const confirmed = confirm(
        `确定删除 ID 为 ${id} 的实验吗？\n\n注意：删除操作会真实修改数据库。已有学生任务的实验可能无法删除。`
    );

    if (!confirmed) {
        return;
    }

    try {
        await requestJson(`${API_BASE}/${id}`, {
            method: "DELETE"
        });

        showToast("实验删除成功");

        await Promise.all([
            loadExperiments(),
            loadStatistics()
        ]);

    } catch (error) {
        showToast(error.message);
    }
}

/* =====================================================
   事件绑定
   ===================================================== */

/**
 * 绑定页面事件
 */
function bindEvents() {
    // 新增实验
    $("addExperimentBtn").addEventListener(
        "click",
        openAddModal
    );

    // 关闭弹窗
    $("closeModal").addEventListener(
        "click",
        closeModal
    );

    $("cancelModal").addEventListener(
        "click",
        closeModal
    );

    // 表单提交
    $("experimentForm").addEventListener(
        "submit",
        saveExperiment
    );

    // 靶场类型切换
    $("labConfigId").addEventListener("change", updateLabConfigFields);

    // DVWA 模块切换
    $("dvwaModule").addEventListener(
        "change",
        updateLessonPathByModule
    );

    // 自定义路径输入
    $("customLessonCode").addEventListener(
        "input",
        () => {
            if ($("dvwaModule").value === CUSTOM_MODULE) {
                $("lessonCode").value =
                    normalizeLessonPath($("customLessonCode").value);
            }
        }
    );

    // 查询
    $("searchBtn").addEventListener("click", () => {
        currentPage = 1;
        loadExperiments();
    });

    // 关键词回车查询
    $("keyword").addEventListener("keydown", event => {
        if (event.key === "Enter") {
            currentPage = 1;
            loadExperiments();
        }
    });

    // 重置查询条件
    $("resetBtn").addEventListener("click", () => {
        $("keyword").value = "";
        $("categoryFilter").value = "";
        $("difficultyFilter").value = "";
        $("statusFilter").value = "";

        currentPage = 1;

        loadExperiments();
    });

    // 修改每页数量
    $("pageSize").addEventListener("change", () => {
        pageSize = Number($("pageSize").value);

        currentPage = 1;

        loadExperiments();
    });

    // 上一页
    $("prevPage").addEventListener("click", () => {
        if (currentPage > 1) {
            currentPage--;
            loadExperiments();
        }
    });

    // 下一页
    $("nextPage").addEventListener("click", () => {
        if (currentPage < totalPages) {
            currentPage++;
            loadExperiments();
        }
    });

    // 实验列表操作：编辑、删除
    $("experimentTable").addEventListener("click", event => {
        const button = event.target.closest(
            "button[data-action]"
        );

        if (!button) {
            return;
        }

        const id = button.dataset.id;

        if (button.dataset.action === "edit") {
            openEditModal(id);

        } else if (button.dataset.action === "delete") {
            deleteExperiment(id);
        }
    });

    // 点击弹窗外部关闭
    $("experimentModal").addEventListener("click", event => {
        if (event.target === $("experimentModal")) {
            closeModal();
        }
    });
}

/* =====================================================
   页面初始化
   ===================================================== */

/**
 * 初始化页面
 */
async function init() {
    bindEvents();

    try {
        await loadCategories();

    } catch (error) {
        console.error("分类加载失败：", error);

        showToast("实验分类加载失败，请检查分类接口");
    }

    try {
        await loadLabConfigs();
    } catch (error) {
        console.error("靶场配置加载失败：", error);
        showToast("靶场配置加载失败，请检查通用靶场管理页面");
    }

    updateLabConfigFields();

    await Promise.all([
        loadExperiments(),
        loadStatistics()
    ]);
}

document.addEventListener("DOMContentLoaded", init);
