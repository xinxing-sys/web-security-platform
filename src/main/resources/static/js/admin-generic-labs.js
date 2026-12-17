
/**
 * 通用靶场管理页面
 *
 * 对应后端接口：
 * GET    /api/admin/generic-labs/configs
 * GET    /api/admin/generic-labs/configs/{id}
 * POST   /api/admin/generic-labs/configs
 * PUT    /api/admin/generic-labs/configs/{id}
 * DELETE /api/admin/generic-labs/configs/{id}
 */

(() => {
    "use strict";

    const API_BASE = "/api/admin/generic-labs/configs";

    const state = {
        pageNum: 1,
        pageSize: 10,
        totalPages: 1,
        loading: false
    };

    const elements = {
        keywordInput: document.getElementById("keywordInput"),
        labTypeFilter: document.getElementById("labTypeFilter"),
        statusFilter: document.getElementById("statusFilter"),
        searchButton: document.getElementById("searchButton"),
        resetButton: document.getElementById("resetButton"),
        pageSize: document.getElementById("pageSize"),
        resultText: document.getElementById("resultText"),
        labTableBody: document.getElementById("labTableBody"),
        pageInfo: document.getElementById("pageInfo"),
        prevButton: document.getElementById("prevButton"),
        nextButton: document.getElementById("nextButton"),

        totalCount: document.getElementById("totalCount"),
        draftCount: document.getElementById("draftCount"),
        enabledCount: document.getElementById("enabledCount"),
        errorCount: document.getElementById("errorCount"),

        errorMessage: document.getElementById("errorMessage"),
        successMessage: document.getElementById("successMessage"),

        addButton: document.getElementById("addButton"),
        configModal: document.getElementById("configModal"),
        configForm: document.getElementById("configForm"),
        configId: document.getElementById("configId"),
        configName: document.getElementById("configName"),
        configCode: document.getElementById("configCode"),
        configType: document.getElementById("configType"),
        accessMode: document.getElementById("accessMode"),
        accessUrl: document.getElementById("accessUrl"),
        configDescription: document.getElementById("configDescription"),
        saveButton: document.getElementById("saveButton"),
        cancelButton: document.getElementById("cancelButton"),
        closeModal: document.getElementById("closeModal"),

        detailModal: document.getElementById("detailModal"),
        detailContent: document.getElementById("detailContent"),
        closeDetailModal: document.getElementById("closeDetailModal"),
        closeDetailButton: document.getElementById("closeDetailButton"),
                // Docker 部署配置弹窗
                deployModal: document.getElementById("deployModal"),
                deployForm: document.getElementById("deployForm"),
                deployLabConfigId: document.getElementById("deployLabConfigId"),
                deployLabName: document.getElementById("deployLabName"),
                deployType: document.getElementById("deployType"),
                imageConfig: document.getElementById("imageConfig"),
                imageConfigGroup: document.getElementById("imageConfigGroup"),
                composeContent: document.getElementById("composeContent"),
                composeContentGroup: document.getElementById("composeContentGroup"),
                composeVersion: document.getElementById("composeVersion"),
                projectName: document.getElementById("projectName"),
                closeDeployModal: document.getElementById("closeDeployModal"),
                cancelDeploy: document.getElementById("cancelDeploy"),
                saveDeploy: document.getElementById("saveDeploy"),

                // 代理配置弹窗
                proxyModal: document.getElementById("proxyModal"),
                proxyForm: document.getElementById("proxyForm"),
                proxyLabConfigId: document.getElementById("proxyLabConfigId"),
                proxyLabName: document.getElementById("proxyLabName"),
                proxyEnabled: document.getElementById("proxyEnabled"),
                basePath: document.getElementById("basePath"),
                upstreamPath: document.getElementById("upstreamPath"),
                adapterType: document.getElementById("adapterType"),
                cookieConfig: document.getElementById("cookieConfig"),
                headerConfig: document.getElementById("headerConfig"),
                rewriteConfig: document.getElementById("rewriteConfig"),
                customConfig: document.getElementById("customConfig"),
                closeProxyModal: document.getElementById("closeProxyModal"),
                cancelProxy: document.getElementById("cancelProxy"),
                saveProxy: document.getElementById("saveProxy")
    };

    /**
     * HTML 转义，避免把后端数据直接作为 HTML 执行。
     */
    function escapeHtml(value) {
        return String(value ?? "").replace(/[&<>"']/g, char => {
            const map = {
                "&": "&amp;",
                "<": "&lt;",
                ">": "&gt;",
                '"': "&quot;",
                "'": "&#39;"
            };
            return map[char];
        });
    }

    /**
     * 统一请求方法。
     */
    async function requestJson(url, options = {}) {
        const config = {
            method: options.method || "GET",
            credentials: "same-origin",
            headers: {
                "Accept": "application/json",
                ...(options.headers || {})
            }
        };

        if (options.body !== undefined) {
            config.headers["Content-Type"] = "application/json";
            config.body = JSON.stringify(options.body);
        }

        const response = await fetch(url, config);

        let result;

        try {
            result = await response.json();
        } catch {
            throw new Error("服务器返回的数据不是有效的 JSON。");
        }

        if (!response.ok) {
            throw new Error(
                result?.message || `请求失败，HTTP 状态码：${response.status}`
            );
        }

        if (result.success !== true) {
            throw new Error(result.message || "操作失败，请稍后重试。");
        }

        return result.data;
    }

    function showError(message) {
        if (elements.errorMessage) {
            elements.errorMessage.textContent = message;
            elements.errorMessage.hidden = false;
        }

        if (elements.successMessage) {
            elements.successMessage.hidden = true;
        }
    }

    function showSuccess(message) {
        if (elements.successMessage) {
            elements.successMessage.textContent = message;
            elements.successMessage.hidden = false;
        }

        if (elements.errorMessage) {
            elements.errorMessage.hidden = true;
        }
    }

    function clearMessages() {
        if (elements.errorMessage) {
            elements.errorMessage.hidden = true;
            elements.errorMessage.textContent = "";
        }

        if (elements.successMessage) {
            elements.successMessage.hidden = true;
            elements.successMessage.textContent = "";
        }
    }

    function formatDate(value) {
        if (!value) {
            return "-";
        }

        const date = new Date(value);

        if (Number.isNaN(date.getTime())) {
            return String(value);
        }

        return date.toLocaleString("zh-CN", {
            year: "numeric",
            month: "2-digit",
            day: "2-digit",
            hour: "2-digit",
            minute: "2-digit",
            second: "2-digit",
            hour12: false
        });
    }

    function getStatusText(status) {
        const map = {
            DRAFT: "草稿",
            ENABLED: "已启用",
            DISABLED: "已停用",
            ERROR: "异常"
        };

        return map[status] || status || "未知";
    }

    function getStatusClass(status) {
        const map = {
            DRAFT: "status-draft",
            ENABLED: "status-enabled",
            DISABLED: "status-disabled",
            ERROR: "status-error"
        };

        return map[status] || "status-other";
    }

    function getLabTypeText(type) {
        const map = {
            DVWA: "DVWA",
            JUICE_SHOP: "OWASP Juice Shop",
            PIKACHU: "皮卡丘靶场",
            CUSTOM: "自定义靶场"
        };

        return map[type] || type || "-";
    }

    function getAccessModeText(mode) {
        const map = {
            URL: "URL 接入",
            DOCKER: "Docker 部署"
        };

        return map[mode] || mode || "-";
    }

    /**
     * 获取列表查询参数。
     */
    function buildQueryParams(pageNum, pageSize, includeFilters = true) {
        const params = new URLSearchParams();

        params.set("pageNum", String(pageNum));
        params.set("pageSize", String(pageSize));

        if (includeFilters) {
            const keyword = elements.keywordInput?.value.trim();
            const labType = elements.labTypeFilter?.value;
            const status = elements.statusFilter?.value;

            if (keyword) {
                params.set("keyword", keyword);
            }

            if (labType) {
                params.set("labType", labType);
            }

            if (status) {
                params.set("status", status);
            }
        }

        return params;
    }

    /**
     * 加载统计数字。
     *
     * 后端没有独立统计接口，因此通过分页查询的 total 获取数量。
     */
    async function loadStatistics() {
        const requests = [
            ["totalCount", ""],
            ["draftCount", "DRAFT"],
            ["enabledCount", "ENABLED"],
            ["errorCount", "ERROR"]
        ];

        await Promise.all(requests.map(async ([elementId, status]) => {
            const target = elements[elementId];

            if (!target) {
                return;
            }

            try {
                const params = new URLSearchParams({
                    pageNum: "1",
                    pageSize: "1"
                });

                if (status) {
                    params.set("status", status);
                }

                const data = await requestJson(
                    `${API_BASE}?${params.toString()}`
                );

                target.textContent = Number(data?.total ?? 0).toLocaleString();
            } catch (error) {
                console.error(`加载 ${elementId} 失败：`, error);
                target.textContent = "-";
            }
        }));
    }

    /**
     * 渲染表格。
     */
    function renderTable(records) {
        if (!elements.labTableBody) {
            return;
        }

        if (!Array.isArray(records) || records.length === 0) {
            elements.labTableBody.innerHTML = `
                <tr>
                    <td colspan="9" class="empty-cell">
                        暂无靶场配置记录
                    </td>
                </tr>
            `;
            return;
        }

        elements.labTableBody.innerHTML = records.map(item => {
            const id = escapeHtml(item.id);
            const name = escapeHtml(item.name);
            const code = escapeHtml(item.code);
            const labType = escapeHtml(getLabTypeText(item.labType));
            const accessMode = escapeHtml(getAccessModeText(item.accessMode));
            const accessUrl = escapeHtml(item.accessUrl || "-");
            const status = escapeHtml(getStatusText(item.status));
            const statusClass = getStatusClass(item.status);
            const createdAt = escapeHtml(formatDate(item.createdAt));

                        const deployButton = item.accessMode === "DOCKER"
                            ? `
                                <button
                                    type="button"
                                    class="action-button"
                                    data-action="deploy"
                                    data-id="${id}"
                                    data-name="${name}">
                                    部署配置
                                </button>
                            `
                            : "";

                        const proxyButton = `
                            <button
                                type="button"
                                class="action-button"
                                data-action="proxy"
                                data-id="${id}"
                                data-name="${name}">
                                代理配置
                            </button>
                        `;

                        const enableButton = item.status !== "ENABLED"
                                && item.accessMode === "URL"
                            ? `
                                <button
                                    type="button"
                                    class="action-button"
                                    data-action="enable"
                                    data-id="${id}">
                                    启用
                                </button>
                            `
                            : "";

            return `
                <tr>
                    <td>${id}</td>
                    <td>${name}</td>
                    <td>${code}</td>
                    <td>${labType}</td>
                    <td>
                        <span class="access-mode">${accessMode}</span>
                    </td>
                    <td title="${accessUrl}">${accessUrl}</td>
                    <td>
                        <span class="status-tag ${statusClass}">
                            ${status}
                        </span>
                    </td>
                    <td>${createdAt}</td>
                    <td>
                        <div class="action-group">

                                                    ${deployButton}
                                                    ${proxyButton}
                                                    ${enableButton}
                            <button
                                type="button"
                                class="action-button"
                                data-action="detail"
                                data-id="${id}">
                                详情
                            </button>
                            <button
                                type="button"
                                class="action-button"
                                data-action="edit"
                                data-id="${id}">
                                编辑
                            </button>
                            <button
                                type="button"
                                class="action-button danger"
                                data-action="delete"
                                data-id="${id}">
                                删除
                            </button>
                        </div>
                    </td>
                </tr>
            `;
        }).join("");
    }

    /**
     * 渲染分页信息。
     */
    function renderPagination(data) {
        const current = Number(data?.current ?? state.pageNum);
        const pages = Number(data?.pages ?? 1);
        const total = Number(data?.total ?? 0);

        state.pageNum = current;
        state.totalPages = Math.max(pages, 1);

        if (elements.pageInfo) {
            elements.pageInfo.textContent =
                `第 ${current} / ${state.totalPages} 页`;
        }

        if (elements.resultText) {
            elements.resultText.textContent = `共 ${total} 条记录`;
        }

        if (elements.prevButton) {
            elements.prevButton.disabled = current <= 1;
        }

        if (elements.nextButton) {
            elements.nextButton.disabled =
                current >= state.totalPages;
        }
    }

    /**
     * 加载配置列表。
     */
    async function loadConfigs() {
        if (state.loading) {
            return;
        }

        state.loading = true;

        if (elements.searchButton) {
            elements.searchButton.disabled = true;
        }

        try {
            const params = buildQueryParams(
                state.pageNum,
                state.pageSize
            );

            const data = await requestJson(
                `${API_BASE}?${params.toString()}`
            );

            renderTable(data?.records || []);
            renderPagination(data || {});
        } catch (error) {
            showError(error.message);

            if (elements.labTableBody) {
                elements.labTableBody.innerHTML = `
                    <tr>
                        <td colspan="9" class="empty-cell">
                            配置列表加载失败，请检查网络或重新登录。
                        </td>
                    </tr>
                `;
            }
        } finally {
            state.loading = false;

            if (elements.searchButton) {
                elements.searchButton.disabled = false;
            }
        }
    }

    /**
     * 打开新增/编辑弹窗。
     */
    function openConfigModal(config = null) {
        clearMessages();

        if (!elements.configForm || !elements.configModal) {
            return;
        }

        elements.configForm.reset();

        if (elements.configId) {
            elements.configId.value = "";
        }

        if (config) {
            elements.configId.value = config.id ?? "";
            elements.configName.value = config.name ?? "";
            elements.configCode.value = config.code ?? "";
            elements.configType.value = config.labType ?? "CUSTOM";
            elements.accessMode.value = config.accessMode ?? "URL";
            elements.accessUrl.value = config.accessUrl ?? "";
            elements.configDescription.value = config.description ?? "";
        } else {
            elements.configType.value = "CUSTOM";
            elements.accessMode.value = "URL";
        }

        elements.configModal.classList.add("show");
    }

    function closeConfigModal() {
        elements.configModal?.classList.remove("show");
    }

    function closeDetailModal() {
        elements.detailModal?.classList.remove("show");
    }

    /**
     * 获取单条配置详情。
     */
    async function getConfigById(id) {
        if (!id) {
            throw new Error("配置 ID 不正确。");
        }

        return await requestJson(
            `${API_BASE}/${encodeURIComponent(id)}`
        );
    }

    /**
     * 打开编辑弹窗。
     */
    async function editConfig(id) {
        try {
            clearMessages();

            const config = await getConfigById(id);

            if (!config) {
                throw new Error("没有获取到配置详情。");
            }

            openConfigModal(config);
        } catch (error) {
            showError(error.message);
        }
    }

    /**
     * 查看详情。
     */
    async function showConfigDetail(id) {
        try {
            clearMessages();

            const config = await getConfigById(id);

            if (!config) {
                throw new Error("没有获取到配置详情。");
            }

            const fields = [
                ["配置 ID", config.id],
                ["靶场名称", config.name],
                ["配置编码", config.code],
                ["靶场类型", getLabTypeText(config.labType)],
                ["接入方式", getAccessModeText(config.accessMode)],
                ["访问地址", config.accessUrl || "-"],
                ["当前状态", getStatusText(config.status)],
                ["创建人 ID", config.createdBy],
                ["创建时间", formatDate(config.createdAt)],
                ["更新时间", formatDate(config.updatedAt)],
                ["描述", config.description || "-"]
            ];

            elements.detailContent.innerHTML = `
                <div class="detail-grid">
                    ${fields.map(([label, value]) => `
                        <div class="detail-item">
                            <span>${escapeHtml(label)}</span>
                            <strong>${escapeHtml(value ?? "-")}</strong>
                        </div>
                    `).join("")}
                </div>
            `;

            elements.detailModal.classList.add("show");
        } catch (error) {
            showError(error.message);
        }
    }

    /**
     * 删除配置。
     */
    async function enableUrlConfig(id) {
        const confirmed = window.confirm(
            "确认启用这个 URL 靶场配置吗？启用后，管理员可以将它关联到新发布的实验。请先确认访问地址属于你有权管理的教学靶场。"
        );

        if (!confirmed) return;

        try {
            clearMessages();
            await requestJson(
                `${API_BASE}/${encodeURIComponent(id)}/enable`,
                { method: "POST" }
            );
            showSuccess("URL 靶场配置已启用。");
            await loadConfigs();
            await loadStatistics();
        } catch (error) {
            showError(error.message);
        }
    }

    async function deleteConfig(id) {
        const confirmed = window.confirm(
            "确定要删除这条靶场配置吗？\n\n" +
            "如果该配置已经被实验或靶场实例引用，后端会阻止删除。"
        );

        if (!confirmed) {
            return;
        }

        try {
            clearMessages();

            await requestJson(
                `${API_BASE}/${encodeURIComponent(id)}`,
                {
                    method: "DELETE"
                }
            );

            showSuccess("靶场配置删除成功。");

            if (state.pageNum > 1 &&
                elements.labTableBody?.querySelectorAll("tr").length <= 1) {
                state.pageNum--;
            }

            await loadConfigs();
            await loadStatistics();
        } catch (error) {
            showError(error.message);
        }
    }



    // =====================================================
    // Docker 部署配置
    // =====================================================

    function updateDeployTypeFields() {
        const isImage = elements.deployType?.value === "IMAGE";

        if (elements.imageConfigGroup) {
            elements.imageConfigGroup.hidden = !isImage;
        }

        if (elements.composeContentGroup) {
            elements.composeContentGroup.hidden = isImage;
        }
    }

    function closeDeployModal() {
        elements.deployModal?.classList.remove("show");
    }

    async function openDeployConfig(id, name) {
        try {
            clearMessages();

            elements.deployForm.reset();
            elements.deployLabConfigId.value = id;
            elements.deployLabName.textContent =
                `${name || "靶场"} - Docker 部署参数`;

            const config = await requestJson(
                `${API_BASE}/${encodeURIComponent(id)}/deploy-config`
            );

            if (config) {
                elements.deployType.value = config.deployType || "IMAGE";
                elements.imageConfig.value = config.imageConfig || "";
                elements.composeContent.value = config.composeContent || "";
                elements.composeVersion.value = config.composeVersion || "";
                elements.projectName.value = config.projectName || "";
            } else {
                elements.deployType.value = "IMAGE";
            }

            updateDeployTypeFields();
            elements.deployModal.classList.add("show");
        } catch (error) {
            showError(error.message);
        }
    }

    async function saveDeployConfig(event) {
        event.preventDefault();
        clearMessages();

        const id = elements.deployLabConfigId.value;

        if (!id) {
            showError("靶场配置 ID 不正确。");
            return;
        }

        const deployType = elements.deployType.value;
        const imageConfig = elements.imageConfig.value.trim();
        const composeContent = elements.composeContent.value.trim();

        if (deployType === "IMAGE") {
            if (!imageConfig) {
                showError("请填写镜像配置 JSON。");
                elements.imageConfig.focus();
                return;
            }

            try {
                JSON.parse(imageConfig);
            } catch {
                showError("镜像配置不是有效的 JSON 格式，请检查括号、引号和逗号。");
                elements.imageConfig.focus();
                return;
            }
        }

        if (deployType === "COMPOSE" && !composeContent) {
            showError("请填写 Docker Compose 内容。");
            elements.composeContent.focus();
            return;
        }

        const payload = {
            deployType: deployType,
            imageConfig: deployType === "IMAGE" ? imageConfig : null,
            composeContent: deployType === "COMPOSE" ? composeContent : null,
            composeVersion: elements.composeVersion.value.trim() || null,
            projectName: elements.projectName.value.trim() || null
        };

        if (elements.saveDeploy) {
            elements.saveDeploy.disabled = true;
            elements.saveDeploy.textContent = "正在保存...";
        }

        try {
            await requestJson(
                `${API_BASE}/${encodeURIComponent(id)}/deploy-config`,
                {
                    method: "PUT",
                    body: payload
                }
            );

            closeDeployModal();
            showSuccess(
                "Docker 部署配置保存成功，当前等待安全检查。"
            );
        } catch (error) {
            showError(error.message);
        } finally {
            if (elements.saveDeploy) {
                elements.saveDeploy.disabled = false;
                elements.saveDeploy.textContent = "保存部署配置";
            }
        }
    }

    // =====================================================
    // 靶场代理配置
    // =====================================================

    function closeProxyModal() {
        elements.proxyModal?.classList.remove("show");
    }

    function validateProxyPath(value, label) {
        const path = value.trim();

        if (!path) {
            throw new Error(`请填写${label}。`);
        }

        if (!path.startsWith("/")) {
            throw new Error(`${label}必须以 / 开头。`);
        }

        if (path.length > 500) {
            throw new Error(`${label}不能超过 500 个字符。`);
        }

        if (
            path.includes("..") ||
            path.includes("\\") ||
            path.includes("?") ||
            path.includes("#")
        ) {
            throw new Error(
                `${label}不能包含 ..、反斜杠、问号或井号。`
            );
        }

        return path;
    }

    function validateOptionalJson(value, label) {
        const text = value.trim();

        if (!text) {
            return null;
        }

        try {
            JSON.parse(text);
        } catch {
            throw new Error(`${label}不是有效的 JSON 格式。`);
        }

        return text;
    }

    async function openProxyConfig(id, name) {
        try {
            clearMessages();

            elements.proxyForm.reset();
            elements.proxyLabConfigId.value = id;
            elements.proxyLabName.textContent =
                `${name || "靶场"} - 代理参数`;

            // 新配置的默认值
            elements.proxyEnabled.checked = true;
            elements.basePath.value = `/lab/${id}`;
            elements.upstreamPath.value = "/";
            elements.adapterType.value = "GENERIC";

            const config = await requestJson(
                `${API_BASE}/${encodeURIComponent(id)}/proxy-config`
            );

            if (config) {
                elements.proxyEnabled.checked =
                    config.proxyEnabled !== false;

                elements.basePath.value = config.basePath || "";
                elements.upstreamPath.value = config.upstreamPath || "/";
                elements.adapterType.value =
                    config.adapterType || "GENERIC";

                elements.cookieConfig.value = config.cookieConfig || "";
                elements.headerConfig.value = config.headerConfig || "";
                elements.rewriteConfig.value = config.rewriteConfig || "";
                elements.customConfig.value = config.customConfig || "";
            }

            elements.proxyModal.classList.add("show");
        } catch (error) {
            showError(error.message);
        }
    }

    async function saveProxyConfig(event) {
        event.preventDefault();
        clearMessages();

        const id = elements.proxyLabConfigId.value;

        if (!id) {
            showError("靶场配置 ID 不正确。");
            return;
        }

        let basePath;
        let upstreamPath;
        let cookieConfig;
        let headerConfig;
        let rewriteConfig;
        let customConfig;

        try {
            basePath = validateProxyPath(
                elements.basePath.value,
                "平台代理基础路径"
            );

            upstreamPath = validateProxyPath(
                elements.upstreamPath.value,
                "上游路径"
            );

            cookieConfig = validateOptionalJson(
                elements.cookieConfig.value,
                "Cookie 配置"
            );

            headerConfig = validateOptionalJson(
                elements.headerConfig.value,
                "Header 配置"
            );

            rewriteConfig = validateOptionalJson(
                elements.rewriteConfig.value,
                "路径重写配置"
            );

            customConfig = validateOptionalJson(
                elements.customConfig.value,
                "自定义配置"
            );
        } catch (error) {
            showError(error.message);
            return;
        }

        const payload = {
            proxyEnabled: elements.proxyEnabled.checked,
            basePath: basePath,
            upstreamPath: upstreamPath,
            adapterType: elements.adapterType.value,
            cookieConfig: cookieConfig,
            headerConfig: headerConfig,
            rewriteConfig: rewriteConfig,
            customConfig: customConfig
        };

        if (elements.saveProxy) {
            elements.saveProxy.disabled = true;
            elements.saveProxy.textContent = "正在保存...";
        }

        try {
            await requestJson(
                `${API_BASE}/${encodeURIComponent(id)}/proxy-config`,
                {
                    method: "PUT",
                    body: payload
                }
            );

            closeProxyModal();
            showSuccess("靶场代理配置保存成功。");
        } catch (error) {
            showError(error.message);
        } finally {
            if (elements.saveProxy) {
                elements.saveProxy.disabled = false;
                elements.saveProxy.textContent = "保存代理配置";
            }
        }
    }



    /**
     * 保存新增或编辑配置。
     */
    async function saveConfig(event) {
        event.preventDefault();
        clearMessages();

        const id = elements.configId.value.trim();

        const payload = {
            name: elements.configName.value.trim(),
            code: elements.configCode.value.trim(),
            labType: elements.configType.value,
            accessMode: elements.accessMode.value,
            accessUrl: elements.accessUrl.value.trim(),
            description: elements.configDescription.value.trim()
        };

        if (!payload.name) {
            showError("请输入靶场名称。");
            elements.configName.focus();
            return;
        }

        if (!payload.code) {
            showError("请输入配置编码。");
            elements.configCode.focus();
            return;
        }

        if (!payload.labType) {
            showError("请选择靶场类型。");
            elements.configType.focus();
            return;
        }

        if (!payload.accessMode) {
            showError("请选择接入方式。");
            elements.accessMode.focus();
            return;
        }

        if (payload.accessMode === "URL" && !payload.accessUrl) {
            showError("URL 接入方式必须填写访问地址。");
            elements.accessUrl.focus();
            return;
        }

        const isEdit = Boolean(id);

        if (elements.saveButton) {
            elements.saveButton.disabled = true;
            elements.saveButton.textContent = "正在保存...";
        }

        try {
            const url = isEdit
                ? `${API_BASE}/${encodeURIComponent(id)}`
                : API_BASE;

            await requestJson(url, {
                method: isEdit ? "PUT" : "POST",
                body: payload
            });

            closeConfigModal();

            showSuccess(
                isEdit
                    ? "靶场配置修改成功。"
                    : "靶场配置新增成功。"
            );

            state.pageNum = isEdit ? state.pageNum : 1;

            await loadConfigs();
            await loadStatistics();
        } catch (error) {
            showError(error.message);
        } finally {
            if (elements.saveButton) {
                elements.saveButton.disabled = false;
                elements.saveButton.textContent = "保存";
            }
        }
    }

    /**
     * 绑定页面事件。
     */
    function bindEvents() {
        elements.searchButton?.addEventListener("click", () => {
            state.pageNum = 1;
            clearMessages();
            loadConfigs();
        });

        elements.resetButton?.addEventListener("click", () => {
            if (elements.keywordInput) {
                elements.keywordInput.value = "";
            }

            if (elements.labTypeFilter) {
                elements.labTypeFilter.value = "";
            }

            if (elements.statusFilter) {
                elements.statusFilter.value = "";
            }

            state.pageNum = 1;
            clearMessages();
            loadConfigs();
        });

        elements.keywordInput?.addEventListener("keydown", event => {
            if (event.key === "Enter") {
                event.preventDefault();
                state.pageNum = 1;
                loadConfigs();
            }
        });

        elements.pageSize?.addEventListener("change", () => {
            state.pageSize = Number(elements.pageSize.value) || 10;
            state.pageNum = 1;
            loadConfigs();
        });

        elements.prevButton?.addEventListener("click", () => {
            if (state.pageNum > 1) {
                state.pageNum--;
                loadConfigs();
            }
        });

        elements.nextButton?.addEventListener("click", () => {
            if (state.pageNum < state.totalPages) {
                state.pageNum++;
                loadConfigs();
            }
        });

        elements.addButton?.addEventListener("click", () => {
            openConfigModal();
        });

        elements.configForm?.addEventListener("submit", saveConfig);


                // Docker 部署配置事件
                elements.deployForm?.addEventListener(
                    "submit",
                    saveDeployConfig
                );

                elements.deployType?.addEventListener(
                    "change",
                    updateDeployTypeFields
                );

                elements.closeDeployModal?.addEventListener(
                    "click",
                    closeDeployModal
                );

                elements.cancelDeploy?.addEventListener(
                    "click",
                    closeDeployModal
                );

                elements.deployModal?.addEventListener("click", event => {
                    if (event.target === elements.deployModal) {
                        closeDeployModal();
                    }
                });

                // 代理配置事件
                elements.proxyForm?.addEventListener(
                    "submit",
                    saveProxyConfig
                );

                elements.closeProxyModal?.addEventListener(
                    "click",
                    closeProxyModal
                );

                elements.cancelProxy?.addEventListener(
                    "click",
                    closeProxyModal
                );

                elements.proxyModal?.addEventListener("click", event => {
                    if (event.target === elements.proxyModal) {
                        closeProxyModal();
                    }
                });

        elements.cancelButton?.addEventListener("click", closeConfigModal);
        elements.closeModal?.addEventListener("click", closeConfigModal);

        elements.closeDetailModal?.addEventListener(
            "click",
            closeDetailModal
        );

        elements.closeDetailButton?.addEventListener(
            "click",
            closeDetailModal
        );

        // 表格按钮使用事件委托。
        elements.labTableBody?.addEventListener("click", event => {
            const button = event.target.closest("button[data-action]");

            if (!button) {
                return;
            }

            const action = button.dataset.action;
            const id = button.dataset.id;

            if (action === "detail") {
                showConfigDetail(id);
            } else if (action === "edit") {
                editConfig(id);
            } else if (action === "delete") {
                deleteConfig(id);
            } else if (action === "deploy") {
                openDeployConfig(id, button.dataset.name);
            } else if (action === "proxy") {
                openProxyConfig(id, button.dataset.name);
            } else if (action === "enable") {
                enableUrlConfig(id);
            }
        });

        // 点击弹窗遮罩层关闭弹窗。
        elements.configModal?.addEventListener("click", event => {
            if (event.target === elements.configModal) {
                closeConfigModal();
            }
        });

        elements.detailModal?.addEventListener("click", event => {
            if (event.target === elements.detailModal) {
                closeDetailModal();
            }
        });

        // 支持键盘 ESC 关闭弹窗。
        document.addEventListener("keydown", event => {
            if (event.key === "Escape") {
                closeConfigModal();
                closeDetailModal();
                closeDeployModal();
                closeProxyModal();
            }
        });

        // 如果页面存在刷新按钮，则绑定刷新功能。
        const refreshButton = document.getElementById("refreshButton");

        refreshButton?.addEventListener("click", async () => {
            clearMessages();
            await loadConfigs();
            await loadStatistics();
        });
    }

    /**
     * 页面初始化。
     */
    async function init() {
        bindEvents();

        if (elements.pageSize) {
            state.pageSize = Number(elements.pageSize.value) || 10;
        }

        await Promise.all([
            loadConfigs(),
            loadStatistics()
        ]);
    }

    document.addEventListener("DOMContentLoaded", init);
})();
