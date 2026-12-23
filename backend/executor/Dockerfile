# RvPort AI 迁移执行器镜像
# 独立于 backend/Dockerfile 构建：pi agent + 迁移技能 + qemu-user-static + RISC-V 交叉工具链。
# 已纳入仓库根默认 Compose 构建；只构建本镜像可用 docker compose build ai-executor。
# 构建示例（受限网络）：
#   docker build -t rvport-ai-executor:local -f backend/executor/Dockerfile \
#     --build-arg APT_URI=http://mirrors.internal/ubuntu \
#     --build-arg NPM_REGISTRY=https://registry.npmmirror.com .
# 注意：构建上下文是仓库根（COPY backend/executor/* 需要）。
# 技能构建期经 git clone 获取（SKILLS_* 构建参数）；改技能或换版本时钉新 SHA 重建本镜像。

ARG UBUNTU_IMAGE=ubuntu:noble
FROM ${UBUNTU_IMAGE}

# apt 源模板化（受限网络可换内网镜像）
ARG APT_URI=http://archive.ubuntu.com/ubuntu
ARG NODEJS_MIRROR=https://npmmirror.com/mirrors/node
ARG NODE_VERSION=22.23.2
ARG NPM_REGISTRY=https://registry.npmjs.com
# pi 1.x（@earendil-works 作用域，0.73 的后继主线）：CLI 参数（--mode json/--print/--skill/
# --no-skills/--no-session/--no-context-files）与 0.73 全部兼容，entrypoint 无需修改；
# Node 要求 >=22.19（镜像 NODE_VERSION=22.23.2 满足）。JSON 事件流类型清单兼容
# （session/agent_start/message_update/toolcall_* 保留；1.x 移除 partial 快照仅影响
# delta 内容，PiEventStreamParser 只消费 delta 字段，无影响）。
ARG PI_PACKAGE=@earendil-works/pi-coding-agent@1.10.0
# Subagent 扩展（第三方 nicobailon/pi-subagents，MIT）：要求 pi >= 1.2.0；
# 通过 pi install 注册（扩展入口 bundle/index.js 由包自带）。
ARG PI_SUBAGENTS_PACKAGE=pi-subagents@0.90.0

RUN rm -f /etc/apt/sources.list.d/ubuntu.sources \
    && echo "Types: deb" > /etc/apt/sources.list.d/rvport.sources \
    && echo "URIs: ${APT_URI}" >> /etc/apt/sources.list.d/rvport.sources \
    && echo "Suites: noble noble-updates noble-backports" >> /etc/apt/sources.list.d/rvport.sources \
    && echo "Components: main universe restricted multiverse" >> /etc/apt/sources.list.d/rvport.sources \
    && echo "Signed-By: /usr/share/keyrings/ubuntu-archive-keyring.gpg" >> /etc/apt/sources.list.d/rvport.sources \
    && apt-get update \
    && apt-get install -y --no-install-recommends \
        ca-certificates curl git xz-utils gnupg \
        qemu-user-static \
        gcc-riscv64-linux-gnu g++-riscv64-linux-gnu \
        gcc g++ \
        make cmake \
        python3 python3-pip python3-venv \
    && rm -rf /var/lib/apt/lists/*

# llvm-22（riscv-optimize 技能的静态分析引擎）：noble 官方源最高只有 llvm-18，
# 技能合同要求 llvm-mca ≥ 22（RVV 1.0/Zvbb/Zvbc 调度模型完整、Dispatch Width 表与 22.x 对齐）。
# 镜像预装 = 运行期容器禁网时技能可直接使用（缺失即 FAIL: INTERNAL_ERROR，运行期不得下载）。
# 源走 LLVM_APT_URI 模板化（受限网络可换私有镜像）；构建期 gpg key/索引下载走 Docker 预定义
# 代理 ARG（http_proxy/https_proxy，daemon 注入或显式传入）。
ARG LLVM_APT_URI=https://apt.llvm.org
RUN curl -fsSL --retry 5 "${LLVM_APT_URI}/llvm-snapshot.gpg.key" | gpg --dearmor -o /usr/share/keyrings/llvm.gpg \
    && echo "deb [signed-by=/usr/share/keyrings/llvm.gpg] ${LLVM_APT_URI}/noble/ llvm-toolchain-noble-22 main" > /etc/apt/sources.list.d/llvm22.list \
    && apt-get update \
    && apt-get install -y --no-install-recommends llvm-22 \
    && ln -sf /usr/bin/llvm-mca-22 /usr/bin/llvm-mca \
    && rm -rf /var/lib/apt/lists/* /etc/apt/sources.list.d/llvm22.list

# node（tar 直装，同 backend/Dockerfile 模式）
RUN curl -fsSL --retry 5 -o /tmp/node.tar.xz "${NODEJS_MIRROR}/v${NODE_VERSION}/node-v${NODE_VERSION}-linux-x64.tar.xz" \
    && tar -xJf /tmp/node.tar.xz -C /usr/local --strip-components=1 \
    && rm -f /tmp/node.tar.xz

# pi agent（版本钉死；registry 可换内网；npm 不读 env 代理，走 config）
# pi 1.10.0（@earendil-works 主线）+ pi-subagents@0.90.0（Subagent 派发扩展，MIT）。
# pi install 会把扩展注册进 agent 配置；子代理进程复用主会话的 provider/model。
ARG NPM_PROXY=""
RUN npm config set registry "${NPM_REGISTRY}" \
    && if [ -n "${NPM_PROXY}" ]; then npm config set proxy "${NPM_PROXY}" && npm config set https-proxy "${NPM_PROXY}"; fi \
    && npm install -g --ignore-scripts "${PI_PACKAGE}" \
    && pi install "npm:${PI_SUBAGENTS_PACKAGE}" \
    && npm cache clean --force

# wxai provider 扩展（env 引用 key，不落盘）
COPY backend/executor/model-provider.mjs /root/.pi/agent/extensions/model-provider.mjs

# 子代理模型注册表修复：父进程经 CLI --extension 加载的 provider 不传递给子会话
# （pi-subagents 设计：子会话只加载 runtime + agent 声明 + required 扩展），
# 子会话解析 "provider/model" 时注册表为空 → "Model not found / No models available"，
# 派发全灭后只能降级串行。settings.json 的 subagents.defaultExtensions 会把本扩展
# 注入所有未显式声明 extensions 的子代理（agents.js resolveSubagentDefaultExtensions），
# 子进程内 registerProvider 重放（BASE_URL/API_KEY/MODEL 环境变量天然继承）→ 注册表非空。
# 生成而非 COPY：packages 路径由 pi install 写入，需在其后原地合并 subagents 键。
RUN python3 -c "import json; p='/root/.pi/agent/settings.json'; s=json.load(open(p)); s['subagents']={'defaultExtensions':['/root/.pi/agent/extensions/model-provider.mjs']}; json.dump(s, open(p,'w'), ensure_ascii=False, indent=2)" \
    && cat /root/.pi/agent/settings.json

# 迁移技能构建期经 git 获取（不再随源码入库）：浅克隆默认分支最新提交 → 去 .git 与运行产物。
# SKILLS_* 模板化（内网可换镜像仓库）：SKILLS_REVISION 缺省取远端默认分支最新；
# CI 会显式传入解析出的 40 位 SHA，使缓存按 SHA 失效、镜像内容可追溯。
# 也可显式传分支名——传 SHA 时等值校验（上游丢提交/改写即构建失败），传分支名取该分支最新。
# clone 走 HTTP(S) 代理（git 不读 env 的注入需要显式 http.proxy；无代理环境留空即直连）。
# 技能目录须可写——脚本会在自身目录下写运行期文件。来源与许可见仓库内 LICENSE、NOTICE 与 README。
ARG SKILLS_REPO_URL=https://github.com/zte-riscv/rvport-skills.git
ARG SKILLS_REVISION=""
ARG SKILLS_PROXY=""
# 目标 ref：空 → 远端默认分支（HEAD）；否则按指定分支/SHA 浅取
RUN REF=${SKILLS_REVISION:-HEAD} \
    && git -c http.proxy=${SKILLS_PROXY} clone --quiet --no-checkout ${SKILLS_REPO_URL} /tmp/skills \
    && git -C /tmp/skills fetch --quiet origin ${REF} --depth=1 \
    && if echo "${SKILLS_REVISION}" | grep -qE '^[0-9a-f]{40}$'; then \
         test "$(git -C /tmp/skills rev-parse FETCH_HEAD)" = "${SKILLS_REVISION}"; \
       fi \
    && git -C /tmp/skills checkout --quiet FETCH_HEAD \
    && rm -rf /tmp/skills/.git \
    && mkdir -p /root/.pi/agent/skills \
    && cp -a /tmp/skills/. /root/.pi/agent/skills/ \
    && rm -rf /tmp/skills

# 技能自带 Subagent 定义聚合进 pi-subagents 发现路径：pi-subagents 只扫描
# ~/.pi/agent/agents/**（User）与项目 config agents/**（Project），不扫 skills/*/agents/——
# 技能自带的 analyzer/worker 定义留在原处会导致派发报 Unknown agent、主 Agent 永远降级串行
# （414a2e31 优化链实测：riscv-asm-analyzer 3 次派发均 Unknown agent）。复制（非移动）保持
# 技能目录自包含；重名技能间以文件名区分（现有 8 个定义无重名）。
RUN mkdir -p /root/.pi/agent/agents \
    && find /root/.pi/agent/skills -path '*/agents/*.md' -exec cp -a {} /root/.pi/agent/agents/ \; \
    && ls /root/.pi/agent/agents/ | grep -c '\.md$'

# 迁移技能的知识库查询脚本（riscv-migrate/scripts/run_query.sh）运行时会执行
# `python3 -m pip install -r requirements-mcp.txt`。Ubuntu 24.04 的系统 Python 受 PEP 668 保护，
# 运行时这一步必然失败（externally-managed-environment）。这里在构建时把依赖直接装好，
# 脚本里的安装就成了空操作，不必在镜像里解除系统 Python 的保护。
# --break-system-packages 只作用于这一次构建期安装；PIP_INDEX_URL 可换内网源。
ARG PIP_INDEX_URL=https://pypi.org/simple
RUN python3 -m pip install --no-cache-dir --break-system-packages \
        -i "${PIP_INDEX_URL}" -r /root/.pi/agent/skills/riscv-migrate/scripts/requirements-mcp.txt

# 入口适配脚本
COPY backend/executor/entrypoint.sh /opt/rvport/entrypoint.sh
RUN sed -i 's/\r$//' /opt/rvport/entrypoint.sh \
    && chmod +x /opt/rvport/entrypoint.sh \
    && if /opt/rvport/entrypoint.sh >/tmp/entrypoint-check.log 2>&1; then exit 1; fi \
    && grep -q 'MODEL' /tmp/entrypoint-check.log \
    && rm /tmp/entrypoint-check.log \
    && git config --global --add safe.directory '*'

ENV PATH="/usr/local/bin:${PATH}"

# 构建期自检：任一失败中断构建（qemu-user-static 包内为 *-static 命名，做兼容链接）。
# 含技能存在性检查：入口脚本以 --skill 加载 riscv-migrate，缺失则每次迁移都会失败。
# pi 1.x 主版本自检（防 npm dist-tag 漂移回 0.x）+ pi-subagents 扩展注册检查。
RUN ln -sf /usr/lib/binfmt.d /usr/bin/.binfmt-alias 2>/dev/null || true \
    && for q in qemu-riscv64; do ln -sf /usr/bin/${q}-static /usr/bin/${q}; done \
    && pi --version | grep -qE "^1\.[0-9]+\.[0-9]+$" \
    && pi list 2>/dev/null | grep -q "pi-subagents" \
    && python3 -c "import json;s=json.load(open('/root/.pi/agent/settings.json'));assert s['subagents']['defaultExtensions']==['/root/.pi/agent/extensions/model-provider.mjs'];assert s['packages']" \
    && llvm-mca --version | grep -q " 22\." \
    && test -f /root/.pi/agent/agents/riscv-asm-analyzer.md \
    && test -f /root/.pi/agent/agents/riscv-verify-runner.md \
    && qemu-riscv64 --version | head -1 \
    && riscv64-linux-gnu-gcc --version | head -1 \
    && make --version | head -1 \
    && cmake --version | head -1 \
    && python3 --version \
    && test -f /root/.pi/agent/skills/riscv-migrate/SKILL.md \
    && test -f /root/.pi/agent/skills/LICENSE \
    && echo 'int main(){return 0;}' > /tmp/t.c \
    && gcc -O2 -o /tmp/t-x86 /tmp/t.c \
    && riscv64-linux-gnu-gcc -static -o /tmp/t-rv /tmp/t.c \
    && qemu-riscv64 /tmp/t-rv \
    && rm -f /tmp/t.c /tmp/t-x86 /tmp/t-rv

WORKDIR /app
# 记录构建期固定的技能提交，便于部署后审计（CI 传入 SKILLS_REVISION）。
LABEL org.rvport.skills.revision="${SKILLS_REVISION}"
ENTRYPOINT ["/opt/rvport/entrypoint.sh"]
