
/**
 * 学生实验详情页：实验报告入口
 *
 * 不修改原有任务状态逻辑，只根据当前任务状态
 * 显示报告提交入口或状态提示。
 */

(function () {
    "use strict";

    /**
     * 初始化报告入口
     */
    function initializeReportEntry() {
        const actionButtons = document.querySelector(".action-buttons");

        if (!actionButtons) {
            console.error("未找到实验详情页操作按钮区域");
            return;
        }

        // 创建报告入口
        const reportLink = document.createElement("a");

        reportLink.id = "experimentReportLink";
        reportLink.className = "experiment-report-link";
        reportLink.textContent = "提交实验报告";
        reportLink.hidden = true;

        // 添加样式
        reportLink.style.display = "inline-flex";
        reportLink.style.alignItems = "center";
        reportLink.style.justifyContent = "center";
        reportLink.style.minHeight = "43px";
        reportLink.style.padding = "0 20px";
        reportLink.style.borderRadius = "8px";
        reportLink.style.background = "#16a34a";
        reportLink.style.color = "#ffffff";
        reportLink.style.fontSize = "13px";
        reportLink.style.fontWeight = "600";
        reportLink.style.textDecoration = "none";
        reportLink.style.cursor = "pointer";
        reportLink.style.boxSizing = "border-box";

        reportLink.addEventListener("mouseenter", function () {
            if (!reportLink.hidden) {
                reportLink.style.background = "#15803d";
            }
        });

        reportLink.addEventListener("mouseleave", function () {
            reportLink.style.background = "#16a34a";
        });

        // 创建状态提示
        const reportStatus = document.createElement("span");

        reportStatus.id = "experimentReportStatus";
        reportStatus.style.display = "none";
        reportStatus.style.padding = "12px 16px";
        reportStatus.style.borderRadius = "8px";
        reportStatus.style.fontSize = "13px";
        reportStatus.style.fontWeight = "600";

        // 放在原有靶场入口之前
        const labLink = document.getElementById("labLink");

        if (labLink) {
            actionButtons.insertBefore(reportLink, labLink);
            actionButtons.insertBefore(reportStatus, labLink);
        } else {
            actionButtons.appendChild(reportLink);
            actionButtons.appendChild(reportStatus);
        }

        /**
         * 根据任务状态刷新报告入口
         */
        function updateReportEntry() {
            const task = currentTask;

            reportLink.hidden = true;
            reportLink.removeAttribute("href");
            reportStatus.style.display = "none";

            if (!task) {
                return;
            }

            switch (task.status) {
                case "IN_PROGRESS":
                    reportLink.href =
                        `/student/tasks/${encodeURIComponent(task.id)}/report`;

                    reportLink.textContent = "提交实验报告";
                    reportLink.hidden = false;

                    reportStatus.style.display = "none";
                    break;

                case "SUBMITTED":
                    reportStatus.textContent =
                        "报告已提交，等待管理员审核";

                    reportStatus.style.display = "inline-flex";
                    reportStatus.style.background = "#fef3c7";
                    reportStatus.style.color = "#92400e";
                    break;

                case "COMPLETED":
                    reportStatus.textContent =
                        "实验已完成，报告审核通过";

                    reportStatus.style.display = "inline-flex";
                    reportStatus.style.background = "#dcfce7";
                    reportStatus.style.color = "#166534";
                    break;

                default:
                    // CLAIMED 等其他状态不显示报告入口
                    break;
            }
        }

        /**
         * 包装原有任务状态渲染函数
         *
         * 原有功能照常执行，然后刷新报告入口。
         */
        const originalRenderTaskState = renderTaskState;

        renderTaskState = function () {
            originalRenderTaskState();

            updateReportEntry();
        };

        // 页面初始化时同步一次
        updateReportEntry();
    }

    // 当前脚本位于页面底部，DOM 已经解析完成
    initializeReportEntry();

})();
