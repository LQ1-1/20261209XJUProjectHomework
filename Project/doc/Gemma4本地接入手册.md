# ExamTracker · Spring AI + Ollama + Gemma 4 本地部署手册

适用于 macOS Apple Silicon、zsh、JDK 21 和本项目。你已下载 Gemma 4，以下流程优先复用本机文件。模型运行在 Ollama 中，Java 通过 Spring AI 的 ChatClient 与 OllamaChatModel 访问它。无需 OpenAI 账号或 API Key。

**第一次使用**　[安装 Ollama](#prepare) → [导入已有权重](#gguf) → [检查模型输出](#probe) → [配置 Spring Boot](#backend) → [打开网页](#web) → [验证两轮对话](#verify)。遇到问题查[第 8 节](#trouble)。

**已经安装并导入过模型**　先用 `ollama list` 查名称，直接从 [2B](#other) 继续。今后日常启动只看[第 7 节](#performance)。

| 窗口 | 程序 | 默认地址 | 检查点 |
|---|---|---|---|
| A | Ollama.app 或终端中的 Ollama 服务 | 127.0.0.1:11434 | 能列出模型并返回九字段 JSON |
| B | IDEA 或 Spring Boot | 127.0.0.1:8080 | MySQL 连接、迁移和公开目录正常 |
| C | Vite 开发服务器 | 127.0.0.1:5173 | 页面可通过同源代理访问后端 |
| D | 终端自检 | 无需启动服务 | 独立测试模型及两轮业务请求 |

浏览器仍然向 `/api/v1/public/ai-rezeption/turns` 发送问题。后端只将本轮文字和待澄清字段交给模型，自己校验目录、处理日期并查询 MySQL。考试卡片、考点官网、证据、报名入口和分页继续使用公开业务数据。原有 Vue 卡片、主题、展开方式、移动端布局与会话存储均保留。

> **从旧配置迁移**　删除 IDEA 或终端中旧的 REZEPTION_ENDPOINT 设置。旧的 8081 端口和 OpenAI 兼容路径已停用。新配置使用 Ollama 根地址 `http://127.0.0.1:11434`，Spring AI 自动追加 `/api/chat`。请勿把 `/api/chat` 或 `/v1` 写进根地址。旧的 REZEPTION_MODEL 会继续生效，需检查是否留有 gemma-4 旧别名。
>
> 开发者 B 的页面与验收材料已随 `LDY` 分支交付（`acceptance/` 与 `tests/acceptance.test.ts`）；合并到 `main` 前，单独检出只有后端的提交不会包含这些文件。切换分支或迁移到另一台 Mac 前请确认分支与工作区状态。

<a id="prepare"></a>
## 1. 安装并启动 Ollama

### 1.1 检查工程和本机环境

新终端不会继承其他终端刚设置的变量。凡是用到 `$ROOT` 的窗口，都先执行以下两行。移动工程后只需修改第一行。

```zsh
export ROOT="$HOME/Documents/c_idea_code/20261209XJUProjectHomework/20261209XJUProjectHomework"
cd "$ROOT" && git status --short --branch
```

在终端 D 执行。根据 [Ollama 的 macOS 安装说明](https://docs.ollama.com/macos)，Mac 需要 macOS 14 或更高版本。项目用 JDK 21，前端建议 Node.js 24。本文的两个自检脚本只用 Python 3 标准库。

```zsh
sw_vers -productVersion
uname -m
java -version
node -v
python3 --version
command -v ollama
lsof -nP -iTCP:11434 -iTCP:8080 -iTCP:5173 -sTCP:LISTEN
```

没有找到 ollama 时执行下一节。若 11434 已被占用，先确认是否已有 Ollama 服务。查看「关于本机」中的统一内存，在「活动监视器 → 内存」观察内存压力。模型大小、量化版本和上下文都会影响可用内存。导入前预留额外磁盘空间保存 Ollama 管理的模型副本。

### 1.2 安装 Mac 应用

1. 进入 [Ollama 官方下载页](https://ollama.com/download/mac) 下载 Mac 安装包，打开后把 Ollama 拖到「应用程序」。
2. 从「应用程序」打开 Ollama，按首次启动提示完成命令行工具安装。保留应用在后台运行。若弹出选模型或下载模型的界面，已有权重时可以跳过。
3. 重新打开终端，执行下面三条命令。第一条显示版本，第二条测试本地 HTTP，第三条列出已经导入的模型。刚装好时模型列表为空很正常。

```zsh
ollama --version
curl -fsS http://127.0.0.1:11434/api/version
ollama list
```

若显示 `command not found`，可在当前终端临时执行以下命令，再检查版本。其他窗口如果也找不到 ollama，需同样设置 PATH 或使用应用提供的命令行工具安装入口。

```zsh
export PATH="/Applications/Ollama.app/Contents/Resources:$PATH"
ollama --version
```

如果 CLI 可用但连接失败，先打开 Ollama.app。只有在不运行图形应用、需要手动管理服务且端口空闲时，才在终端 A 执行下面的命令并保留窗口。两种启动方式只选一种。

```zsh
OLLAMA_HOST=127.0.0.1:11434 ollama serve
```

本机使用时保持回环监听。无需开启跨域或对局域网公开模型端口。请选本机权重，避免带 `-cloud` 的远端模型。Spring AI 已配置禁止自动拉取，应用启动不会代你下载模型。安装软件和首次解析 Maven 依赖通常需要联网。

<a id="gguf"></a>
## 2A. 将已下载的模型导入 Ollama

先检查文件来源、完整名称、量化和变体。优先选择指令微调版本，常标为 IT 或 Instruct。本文约定新模型的本地名字为 **gemma4-local**，可以自定义，但必须与后端设置一致。不要将权重放进 Git、Spring resources 或 Vue public。

| 你手上的内容 | 选择 |
|---|---|
| 一个完整的主权重 .gguf 文件 | 2A.1 |
| 多个同一量化版本的 .gguf 分片 | 2A.2 |
| 带 config.json、分词器及 .safetensors 的模型目录 | 2A.3 |
| 已出现在 ollama list 中 | 跳至 2B |
| 只有压缩包、LoRA 增量、mmproj 视觉投影或缓存碎片 | 先确认有可加载的完整主权重。项目只使用文本功能 |

### 2A.1 单个 GGUF，推荐先试这条

执行 `ollama list`。如已经有同名模型，请先用 2B 验证，或换一个尚未使用的名称，避免覆盖该标签。以下命令用 macOS 文件选择框选主文件，再在临时目录用符号链接处理路径中的空格和中文。它只创建一个小的 Modelfile 和链接，Ollama 会自己读取并导入模型。

```zsh
MODEL="$(osascript -e 'POSIX path of (choose file with prompt "选择 Gemma 4 主 GGUF 文件")')"
ls -lh "$MODEL"
```

确认文件正确后，在同一个终端执行。若上一条取消选择，请重新选择文件。

```zsh
(
  set -eu
  test -f "$MODEL"
  IMPORT_DIR="$(mktemp -d)"
  ln -s "$MODEL" "$IMPORT_DIR/model.gguf"
  cd "$IMPORT_DIR"
  printf 'FROM ./model.gguf\n' > Modelfile
  ollama create gemma4-local -f Modelfile
)
```

等待命令成功，再用 2B 检查。原始文件仍在原处。若提示架构不支持或模板错误，核对 Ollama 版本、Gemma 4 具体变体和文件来源，不能靠改文件后缀解决。能导入也需要继续验证指令模板和结构化输出。

### 2A.2 分片 GGUF

依据 [Ollama 模型导入说明](https://docs.ollama.com/import)，将同一模型同一量化的全部分片放在同一目录，保留原文件名。下例假设文件名形如 `gemma4-Q4_K_M-00001-of-00003.gguf`。将路径和匹配模式替换为实际值，确保只匹配这组分片，避免把视觉投影或其他量化文件也包含进去。

```zsh
(
  set -eu
  cd "$HOME/Models/Gemma4"
  ls -lh gemma4-Q4_K_M-*-of-*.gguf
  FILE="$(mktemp ./Modelfile.XXXXXX)"
  printf 'FROM ./gemma4-Q4_K_M-*-of-*.gguf\n' > "$FILE"
  ollama create gemma4-local -f "$FILE"
)
```

### 2A.3 Safetensors 目录

先看模型卡，确认是 Ollama 当前版本支持的架构及权重格式。MLX 量化目录也可能含 .safetensors，不能仅靠扩展名判断兼容性。对支持的完整目录，可以按官方说明在包含 config.json 的目录下用 `FROM .` 导入。若报架构不支持就停止，保留原件，先查对应模型卡的转换或导出要求。

```zsh
(
  set -eu
  cd "$HOME/Models/Gemma4"
  test -f config.json
  FILE="$(mktemp ./Modelfile.XXXXXX)"
  printf 'FROM .\n' > "$FILE"
  ollama create gemma4-local -f "$FILE"
)
```

<a id="other"></a>
## 2B. 确认模型名、加载与预热

在终端 D 执行。若列表里已有其他名字，例如 `gemma4:e4b`，把下方变量替换成该名字，并同步修改第 4 节的 IDEA 或终端 B 配置。不要猜测标签，也不要先执行可能触发下载的 run 命令。

```zsh
ollama list
export REZEPTION_MODEL='gemma4-local'
ollama show "$REZEPTION_MODEL"
ollama show --modelfile "$REZEPTION_MODEL"
```

`gemma4-local:latest` 对应省略默认标签的 `gemma4-local`。若已有模型的标签不是 latest，请保留冒号及标签。官方模型命名可查 [Gemma 4 模型库](https://ollama.com/library/gemma4)。只有在明确打算另外下载权重时，才需要使用 pull。

下一步可直接运行第 3 节，顺便预热。若要测冷启动，先记录服务刚启动时的模型状态，再单独计时。运行后用 `ollama ps` 查看当前载入的模型。list 表示已安装，ps 表示正在内存中运行，闲置后从 ps 消失无需重新导入。

<a id="probe"></a>
## 3. 单独检查模型是否满足项目的 JSON 契约

终端 D 先按第 1 节设置 ROOT，并确认第 2B 节已导出实际模型名。这里直连 [Ollama 原生聊天接口](https://docs.ollama.com/api/chat)，用 [format 约束结构](https://docs.ollama.com/capabilities/structured-outputs)，无需 MySQL 或 Spring Boot。若已使用其他模型名，保留下方第二行的默认值展开写法，已有值会优先使用。

```zsh
export REZEPTION_OLLAMA_BASE_URL='http://127.0.0.1:11434'
export REZEPTION_MODEL="${REZEPTION_MODEL:-gemma4-local}"
```

一次复制下面的完整代码块，包含最后一行 PY。它从工程读取当前系统提示词，向本机发送固定示例，检查字段和语义，不会修改项目。首次给模型 30 秒是为了区分冷启动和格式故障，正式应用默认仅等待 8 秒。

```zsh
python3 - <<'PY'
import json, os, pathlib, textwrap, time, urllib.request, urllib.error, urllib.parse
endpoint = os.environ['REZEPTION_OLLAMA_BASE_URL'].rstrip('/') + '/api/chat'
if urllib.parse.urlsplit(endpoint).hostname not in ('localhost','127.0.0.1','::1'):
    raise SystemExit('请使用本机服务地址')
src = pathlib.Path(os.environ['ROOT']) / 'Project/Workplace/Backend/src/main/java/com/examtracker/rezeption/LocalIntentModel.java'
prompt = textwrap.dedent(src.read_text(encoding='utf-8').split('PROMPT = """',1)[1].split('"""',1)[0]).lstrip()
fields = {k: {'type':'string'} for k in 'action exam level country city center dateKind period language'.split()}
fields['action']['enum'] = ['EXAMS','CENTERS','FOLLOW','RESET','OUT_OF_SCOPE']
fields['dateKind']['enum'] = ['EXAM','REGISTRATION','AMBIGUOUS','CLEAR','KEEP']
fields['language']['enum'] = ['', 'zh-CN', 'en']
schema = dict(type='object',properties=fields,required=list(fields),additionalProperties=False)
body = dict(model=os.environ['REZEPTION_MODEL'],stream=False,think=False,
    messages=[dict(role='system',content=prompt+'\nPending field: '),
              dict(role='user',content='德国下个月 Goethe B1 考试日期')],
    format=schema,options=dict(temperature=0,num_predict=256))
request = urllib.request.Request(endpoint, json.dumps(body,ensure_ascii=False).encode(),
                                 {'Content-Type':'application/json'})
start = time.monotonic()
try:
    with urllib.request.urlopen(request,timeout=30) as response:
        data = json.load(response)
except urllib.error.HTTPError as e:
    raise SystemExit(f'模型端 HTTP {e.code}，请检查地址、模型 ID、鉴权和 JSON Schema 支持')
except OSError as e:
    raise SystemExit(f'连接失败或超时：{e}')
print('模型请求耗时 %.2f 秒' % (time.monotonic()-start))
try:
    result = json.loads(data['message']['content'])
except (KeyError,IndexError,TypeError,ValueError):
    raise SystemExit('响应缺少可解析的 message.content，请检查聊天模板、流式和截断')
if not isinstance(result,dict) or set(result) != set(fields):
    raise SystemExit('字段数或名称不符')
for k,v in result.items():
    if not isinstance(v,str) or len(v)>200 or ('enum' in fields[k] and v not in fields[k]['enum']):
        raise SystemExit('字段值不符：'+k)
if result['language'] not in ('zh-CN','en',''):
    raise SystemExit('language 取值不符')
print(json.dumps(result,ensure_ascii=False,indent=2))
print('结构通过。再按下表检查实际含义。')
PY
```

| 字段 | 本例期望 |
|---|---|
| action | EXAMS |
| exam、level | Goethe 或 Goethe-Zertifikat，等级 B1 |
| country | 德国、Germany、Deutschland 或 DE |
| city、center | 均为空字符串 |
| dateKind、period | EXAM、NEXT_MONTH |
| language | zh-CN |

**结构通过后再看语义。** 返回 REGISTRATION 会查到报名开放时间，返回具体日期可能绕过浏览器时区的相对日期计算。若出现 Markdown 代码围栏、解释文字、漏字段、null 或截断，先解决聊天模板和约束兼容性。建议连续执行三次，分开记录第一次和随后两次耗时。

<a id="backend"></a>
## 4. 让 Spring Boot 使用模型

### 4.1 确认变量生效的位置

终端 D 的 export 仅影响 D 及其子进程。启动 Java 的终端 B 或 IDEA 运行配置需要单独设置。配置文件在 [application.yml](../Workplace/Backend/src/main/resources/application.yml)，无需把自己的绝对路径写进源码。

| 环境变量 | 工程默认值 | 首次联调建议 |
|---|---|---|
| REZEPTION_OLLAMA_BASE_URL | http://127.0.0.1:11434 | 仅填协议、主机和端口 |
| REZEPTION_MODEL | gemma4-local | 与自检成功的模型 ID 一致 |
| REZEPTION_TIMEOUT_MS | 8000 | 先用 8000。Java 限制在 1 至 9000 毫秒 |
| REZEPTION_CONCURRENCY | 2 | 单推理槽先设 1，达到上限立即返回 429 |
| REZEPTION_MAX_LENGTH | 500 | 保持默认。按 Java 去除两端空白后的字符串长度计算 |

本工程使用 [Spring AI Ollama 模块](https://docs.spring.io/spring-ai/reference/2.0/api/chat/ollama-chat.html)，在 LocalIntentModel 中显式构建客户端。配置文件把前两个变量映射到 spring.ai.ollama.base-url 和 spring.ai.ollama.chat.model。当前仅上表列出的变量属于此功能的配置，其他 Starter 参数不自动生效。首次更新工程后，IDEA 里在 Maven 工具窗口重新加载项目，等待依赖解析结束。

### 4.2 方式一，沿用 IntelliJ IDEA 的现有运行配置

1. 打开 Backend 工程，找到原来运行 `com.examtracker.ExamTrackerApplication` 的配置。建议复制一份命名为 `ExamTracker Local Gemma 4`，保留原 JDK、模块和数据库变量。
2. 在 **Run → Edit Configurations** 选择这个配置。找到 **Environment variables**，如果没有显示，先在 **Modify options** 中启用。逐行加入上表前两项和 `REZEPTION_CONCURRENCY=1`。不要把这些内容填进 Program arguments。
3. 检查启动使用的数据库。此次 Spring AI 改动没有新增数据库迁移。首次运行含 V13 的后端时 Flyway 会自动创建考点关联表。开发调试优先使用独立测试库，已有重要数据先备份。不要在业务库执行重建脚本，也不要对业务库开启 EXAMTRACKER_TEST_DB。
4. 停止已有的重复后端实例，再启动新配置。变量修改后要重启 Java。运行配置不要共享到 Git，尤其不能提交密码。

### 4.3 方式二，从终端 B 启动

先设置 ROOT。如果数据库环境变量已经在终端 B 配好，直接跳到本节第二个代码块。只在 IDEA 里配置过变量时，终端不会自动继承。当前工程不会自动读取 .env。

```zsh
read 'EXAMTRACKER_DB_URL?请输入已有 JDBC 地址，例如 jdbc:mysql://127.0.0.1:3306/examtracker：'
read 'EXAMTRACKER_DB_USERNAME?请输入数据库用户名：'
read -s 'EXAMTRACKER_DB_PASSWORD?请输入数据库密码：'
printf '\n'
export EXAMTRACKER_DB_URL EXAMTRACKER_DB_USERNAME EXAMTRACKER_DB_PASSWORD
```

新空库且还没有超级管理员时，按[后端初始化说明](../Workplace/Backend/README.md)另设 SUPER_ADMIN_USERNAME 和 SUPER_ADMIN_PASSWORD。初始化完成后可从运行环境移除这两项。已有管理员的数据库不需要再次初始化。

```zsh
cd "$ROOT/Project/Workplace/Backend"
export REZEPTION_OLLAMA_BASE_URL='http://127.0.0.1:11434'
export REZEPTION_MODEL='gemma4-local'
export REZEPTION_CONCURRENCY=1
export REZEPTION_TIMEOUT_MS=8000
./mvnw spring-boot:run
```

务必把上面的模型名和地址换成第 3 节验证通过的值。若已有打包好的当前版本，也可在同一目录使用 `java -jar target/examtracker-0.1.0-SNAPSHOT.jar` 启动，二选一即可。

终端 D 验证后端。第一条应返回 JSON，检查 types 中是否有 Goethe-Zertifikat、levels 中是否有 B1。第二条只输出 HTTP 状态，不显示令牌。

```zsh
curl -fsS http://127.0.0.1:8080/api/v1/public/catalog | python3 -m json.tool
curl -sS -o /dev/null -w 'CSRF HTTP %{http_code}\n' http://127.0.0.1:8080/api/v1/auth/csrf
```

后端能够启动并返回目录，只能证明 Java 与数据库可用。真正的模型请求发生在提交一轮对话时。

<a id="web"></a>
## 5. 启动页面并验证第一轮

终端 C 设置 ROOT 后执行。若缺少依赖，先在 Frontend 目录执行一次 `npm ci`，安装需要访问软件包源。已有可用依赖时可跳过。

```zsh
cd "$ROOT/Project/Workplace/Frontend"
ls src/public/chat/Chat.vue
export EXAMTRACKER_API_ORIGIN='http://127.0.0.1:8080'
npm run dev -- --host 127.0.0.1 --port 5173 --strictPort
```

1. 打开 [AI Rezeption](http://127.0.0.1:5173/ai-rezeption)，选简体中文，点击「新对话」。
2. 输入 **德国的 Goethe**。预期先询问等级，能看到 B1 等选项。如果直接出现 B1 场次，检查模型是否擅自补了等级。
3. 点击 **B1**。预期保留德国，响应为 EXAMS、CENTERS 或 EMPTY。空库出现 EMPTY 完全可能。
4. 继续输入 **下个月哪天能考？**，查看条件中显示的考试起止日期。再开新对话输入 **德国 Goethe B1 下个月何时开始报名？**，确认显示的是报名开始日期。
5. 刷新页面查看会话是否恢复。输入 **重新查** 应清除查询条件，点击「新对话」还应清除历史消息。
6. 切换英语，输入 **Where can I take Goethe B1 in Germany?**。如果缺少考点证据，应显示没有已确认考点。切换语言不会翻译历史对话。

开发时统一使用 `127.0.0.1:5173`，不要在 localhost 和 127.0.0.1 之间切换。项目 [Vite 代理](../Workplace/Frontend/vite.config.ts) 在本机 HTTP 开发模式处理 Secure 会话 Cookie。直接从 8080 用普通 HTTP 工具重放请求可能丢失 Cookie。生产环境使用同源 HTTPS，保留 Secure 和 CSRF 保护。

<a id="verify"></a>
## 6. 用实际响应确认模型接通

### 6.1 浏览器检查

打开开发者工具的 Network，筛选 `turns`，重新发送问题。请求应为 POST 到 `/api/v1/public/ai-rezeption/turns`。网页只调用 ExamTracker。检查请求体里的 message、uiLocale、timeZone 和 context。第一轮 context 为 null，下一轮应带回上一轮完整的 context。

| 响应 kind | 核对内容 |
|---|---|
| CLARIFY | field 指出缺少的条件，例 LEVEL。context.query.countryIds 保留德国 |
| EXAMS | query 是实际条件。page=1、size=10，页面初次最多展示 5 张。检查 total、考试日期、报名批次及来源 |
| CENTERS | 看 sessionAvailability、evidence.sessionId 或 sourceUrl 和 verifiedAt。官网与证据链接可能不同 |
| EMPTY | 查询成功，当前范围内没有可确认的数据。查看原条件后再决定是否放宽 |
| OUT_OF_SCOPE | 例如询问考试通过率或剩余考位，不能生成猜测数字 |
| RESET | context 为 null。下一轮不继承之前的考试和地点 |

### 6.2 可复制的两轮接口自检

在 A、B、C 均运行时，在终端 D 复制整个代码块。它通过 Vite 获取匿名会话，自动附带 CSRF 头和上一轮条件。它不会写入考点、考试或管理员数据。若有场次，还会把第一页与公开查询进行比较。使用其他 Vite 端口时只改 base。

```zsh
python3 - <<'PY'
import json, urllib.request as clientlib, urllib.parse as url, urllib.error, http.cookiejar, time
base = 'http://127.0.0.1:5173/api/v1/'
client = clientlib.build_opener(clientlib.HTTPCookieProcessor(http.cookiejar.CookieJar()))
def call(path, payload=None, csrf=None):
    req = clientlib.Request(base+path)
    if payload is not None:
        req.data = json.dumps(payload,ensure_ascii=False).encode()
        req.add_header('Content-Type','application/json')
        req.add_header(csrf['headerName'],csrf['token'])
    try:
        with client.open(req,timeout=12) as res:
            return json.load(res)
    except urllib.error.HTTPError as e:
        try:
            detail = json.load(e)
        except ValueError:
            detail = {}
        raise SystemExit(f"HTTP {e.code} {detail.get('code','')} requestId={detail.get('requestId','-')}")
ctx = None
for message in ['德国的 Goethe','B1']:
    start = time.monotonic()
    token = call('auth/csrf')
    reply = call('public/ai-rezeption/turns',
        dict(message=message,uiLocale='zh-CN',timeZone='Asia/Shanghai',context=ctx),token)
    ctx = reply.get('context')
    print(message,reply['kind'],reply.get('field',''),round(time.monotonic()-start,2),'秒')
    query = reply.get('query') or (ctx or {}).get('query') or {}
    params = {k:','.join(map(str,v)) if isinstance(v,list) else v for k,v in query.items() if v is not None}
    print('条件',params)
    if message == '德国的 Goethe':
        if reply.get('field') != 'LEVEL' or not query.get('countryIds'):
            raise SystemExit('首轮未保留国家并追问等级，检查模型输出和公开目录')
        country = query['countryIds']
    elif query.get('countryIds') != country or not query.get('levelIds'):
        raise SystemExit('第二轮没有保留国家或未确认等级')
    if reply['kind'] == 'EXAMS':
        ref = call('public/exams?'+url.urlencode(params))
        same = all(ref[k] == reply[k] for k in ('items','page','size','total'))
        print('与公开接口第一页一致',same,'总数',ref['total'])
PY
```

若返回值无法解析且正文是 HTML，先检查端口、代理和路径。若结果不一致，先核对两次请求之间是否有发布或归档变化，再比对参数、排序和批次。这里记录的是 HTTP 时间，页面渲染耗时另测。

### 6.3 模型成功但没有考试数据

先打开[筛选首页](http://127.0.0.1:5173/)手动选择同一国家、等级和日期。如果筛选页也为空，按以下顺序查业务数据。

1. [V12 迁移](../Workplace/Backend/src/main/resources/db/migration/V12__goethe_intake.sql) 当前仅开放中国以外的 Goethe-Zertifikat。首次验证用德国 Goethe B1。上海雅思无法代表当前生产范围，不要为测试临时改生产视图。
2. 检查考试类型、等级、国家、城市、考点及其父级是否启用，场次是否已发布、尚未归档、状态有效。报名日期按报名窗口开始日期匹配。
3. 没有当前场次时，如确有官方依据，可在[管理员后台](http://127.0.0.1:5173/admin)进入「基础数据 → 地理字典 → 考试中心」，选择国家和城市，打开「考试关联」。选择类型和适用等级，填入官方证据 URL 和人工核验时间（UTC），确认启用后保存。只有真实核验过的关联才应录入。
4. `NO_SESSIONS_IN_RANGE` 表示其他日期有当前场次，`NO_CURRENT_SESSIONS` 表示只有其他有效证据。仅有地理记录、取消、延期未定或单独归档均不足以确认考点。

<a id="performance"></a>
## 7. 预热、验收与日常使用

第一次运行先记录从启动推理服务到健康检查成功的时间。若要测真正的冷请求，在启动服务后不要先运行第 3 节，直接发出第一轮对话。随后用同样的问题再查三次，分开记录模型、后端和页面耗时。检查 Java 日志时在 Backend 目录执行以下命令。IDEA 的工作目录或 EXAMTRACKER_LOG_DIR 配置可能改变实际日志路径。

```zsh
grep 'rezeption id=' logs/application.log | tail -20
```

成功请求可用响应头 X-Request-Id、失败请求可用响应体 requestId 对照日志。不要分享 Cookie、CSRF 令牌、数据库密码或包含真实对话的完整网络抓包。页面会在标签页的 sessionStorage 保存会话，使用公用设备后点击「新对话」。

**正式验收**　工作区含[40 条中英文固定用例](../Workplace/Frontend/acceptance/cases.ts)、[固定验收数据](../Workplace/Frontend/acceptance/seed.sql)、[纯判定与汇总](../Workplace/Frontend/acceptance/judge.ts)、[真实浏览器执行器](../Workplace/Frontend/acceptance/live.ts)和[验收记录](AI_REZEPTION_ACCEPTANCE.md)。**当前状态为方案 C：用例、执行器和记录模板已交付，真实模型与浏览器验收尚未执行，记录中的实测栏均为“阻塞（待实测）”；下列数字不能由测试桩或本次交付推断。**

准备独立验收库（不要对生产库或共享联调库执行，脚本会清空并重建样例业务数据），在后端连接该库并启动后端、Ollama 与 Vite 后，再运行执行器：

```zsh
mysql --default-character-set=utf8mb4 -u root -p examtracker_acceptance < acceptance/seed.sql
cd "$ROOT/Project/Workplace/Frontend"
REPORT="$(mktemp -t rezeption-live)"
node --experimental-strip-types acceptance/live.ts http://127.0.0.1:5173 > "$REPORT"
printf '记录文件 %s\n' "$REPORT"
tail -1 "$REPORT"
```

macOS 已安装 Chrome 时默认使用 `chrome` 通道；未安装 Playwright Chromium 的 Windows 环境可先安装 Edge 并设置 `PLAYWRIGHT_CHANNEL=msedge`。执行器会先核对独立库中的场次数量、目录与考点；数据不符、接口不可达或浏览器无法启动时，全部用例记为阻塞并退出 `2`。没有真实模型时返回的 `503 AI_UNAVAILABLE` 也记为阻塞，不记为失败或通过。`seed.sql` 的相对日期按执行时的北京时间生成，跨月或换日运行后要重新核对记录中写明的日期映射。

执行器按轮记录，首轮单列；每条用例开始前会清空会话存储并刷新页面。失败轮数不能直接换算成失败用例数。页面与接口都核对后才计为通过。人工检查每条用例的追问、ID、起止日期、卡片和文案。设计目标是 40 条至少 38 条通过，必问和日期类型全部通过，预热后至少 95% 请求在 3 秒内显示结果。浏览器 10 秒进入超时流程。

| 每次更换模型或参数后记录 | 当前值 |
|---|---|
| 模型完整名称、量化、文件版本 | 待实测（方案 C 未运行） |
| Mac 芯片、内存、运行时与版本 | 待实测 |
| 上下文、并发、超时、是否关闭思考 | 代码默认：超时 8000ms、并发 2、关闭思考；待实测填写实际值 |
| 加载时间、首轮耗时、预热方式 | 待实测（首轮由执行器单列） |
| 预热后 P95、3 秒内请求占比 | 待实测（至少 20 个预热后样本才判定） |
| 中文与英文通过数、失败编号和阻塞原因 | 待实测（记录模板见验收记录第 5 节） |

完整流程、固定 ID、判定规则以及范围边界（上海雅思不在当前生产范围）见[验收记录](AI_REZEPTION_ACCEPTANCE.md)。

### 7.1 下次启动与关闭

1. 打开 Ollama.app。在终端 D 用 `ollama list` 确认本地模型仍在，无需再执行 create。要预热就先运行第 3 节。
2. 在 IDEA 启动保存过的配置，或在终端 B 重新设置变量后启动 Spring Boot。终端 C 启动 Vite，再打开对话页。
3. 关闭时先停止 Vite、Spring Boot。需要释放模型内存时执行 `ollama stop gemma4-local`，名称按实际替换。需要停止服务时从菜单栏退出 Ollama.app，手工运行 serve 则在对应终端按 Ctrl+C。
4. 更换权重时用新名称导入，检查新模型后切换 REZEPTION_MODEL 并重启后端。要回退就填回旧模型名。无需重建数据库。只关闭模型时，普通筛选页仍可独立工作。

<a id="trouble"></a>
## 8. 按故障现象定位

| 现象 | 先查哪里 | 处理 |
|---|---|---|
| command not found | 终端 A 的 PATH | 检查 Ollama.app 是否在应用程序目录，按 1.2 设置 PATH |
| Address already in use | 第 1 节端口检查 | 改模型端口时同步改 B 和 D 的完整地址。改后端端口时同步改 C 的 EXAMTRACKER_API_ORIGIN |
| unknown architecture、缺分片、模板错误 | 运行时版本、文件格式 | 核对 Ollama 版本、主权重、同组分片和聊天模板。先用 ollama show --modelfile 查看导入结果 |
| 进程被系统终止、内存压力高 | 活动监视器 | 关闭重复模型实例，保持单并发。可尝试减小上下文，确保仍能容纳提示词、用户输入和 256 个输出 token |
| 连接被拒绝 | 终端 A | 确认应用正在运行，检查 /api/version 和 ollama list。不要同时开启两个 serve |
| model not found | ollama list | 检查实际名称与标签、当前服务地址和运行账户。应用不会自动拉取 |
| 模型只返回解释、思考或空字符串 | 第 3 节 | 检查模板是否支持 system 消息、think=false 和结构化输出。必要时升级 Ollama 或更换已确认兼容的指令权重 |
| 模型端 400、401、404 | 第 3 节 | 检查 format、模型名和根地址是否误带 /api/chat 或 /v1。Java 会把多数此类上游错误映射为 503 AI_UNAVAILABLE |
| 后端启动失败 | 终端 B | 核查 JDK 21、数据库连接、Flyway、首次管理员变量。遇迁移错误先备份和核对历史，勿删除迁移记录或重建业务库 |
| 网页找不到 AI Rezeption | 终端 C | 确认 B 的 Chat.vue 仍在工作区，打开 Vite 地址。生产服务器须让该路径刷新回退到 index.html |
| 400 INVALID_REQUEST | turns 请求体 | 检查非空输入、时区、日期顺序和 context。升级后先开新对话，清掉过期条件 |
| 403 | CSRF 与会话 | 通过 Vite 同源访问，检查令牌和 Cookie 是否来自同一会话。已登录且要求改密时先完成改密 |
| 429 AI_BUSY | 并发与上游负载 | 停止并行测试，单轮重试。确认模型能同时处理多个请求后再增加并发 |
| 502 AI_OUTPUT_INVALID | 第 3 节的 content | 查缺失或多余字段、大小写、非字符串、推理文本和截断。每个字段最多 200 个 Java 字符单位 |
| 503 AI_UNAVAILABLE | 终端 A 和 B | 先做第 3 节，再核对 B 的环境变量。注意 IDEA 不会自动继承其他终端里的 export |
| 503 QUERY_UNAVAILABLE | 数据库和后端 | 查数据库连接、V13、目录和公开查询。重启模型通常解决不了数据库故障 |
| 504 AI_TIMEOUT 或页面超时 | 三段耗时 | Java 建连超时 2 秒，推理默认 8 秒，查询事务预算 2 秒。先预热、关闭思考、减少并发。单改模型超时无法延长前端 10 秒限制 |
| 有 JSON 但语义错 | 第 3、6 节 | 对照 action、dateKind、period。先确认用了指令版与正确模板，再考虑调整提示词和回归测试 |
| EMPTY 或考点不显示 | 第 6.3 节 | 对比筛选页及启用范围，核对真实证据和状态。模型不会生成数据库里没有的场次 |

## 9. 需要改代码时从哪里开始

- [模型请求与系统提示词](../Workplace/Backend/src/main/java/com/examtracker/rezeption/LocalIntentModel.java) 和 [意图字段](../Workplace/Backend/src/main/java/com/examtracker/rezeption/IntentModel.java) 决定兼容协议。当前 temperature 和 num_predict 写在 Java 中，更改后须重新构建。第 3 节脚本也需同步变更。
- [匿名入口和错误映射](../Workplace/Backend/src/main/java/com/examtracker/rezeption/TurnController.java)、[多轮处理](../Workplace/Backend/src/main/java/com/examtracker/rezeption/Conversation.java)、[条件校验](../Workplace/Backend/src/main/java/com/examtracker/rezeption/Conditions.java) 和 [日期解析](../Workplace/Backend/src/main/java/com/examtracker/rezeption/Dates.java) 负责业务语义。
- [公开场次与考点证据](../Workplace/Backend/src/main/java/com/examtracker/exam/session/PublicSchedule.java)、[接口设计](AI_REZEPTION_API.md) 和 [后端验证记录](../Workplace/Backend/AI_REZEPTION.md) 可用于核对 DTO 及可见性。

## 10. 本次迁移已验证的范围

- 使用 JDK 21、独立 MySQL 和模拟 Ollama 端点执行 Maven 打包，122 项测试通过，未跳过测试。
- 前端生产构建成功。考试卡片和对话页的 9 项 Playwright 测试通过，包含 1440 和 375 像素宽度。页面测试使用接口样例。
- 第 3 节和第 6.2 节的脚本已使用本机模拟 Ollama 服务验证。第 6.2 节经过真实 Vite 代理、打包后的 Spring Boot 和临时 MySQL。第一轮返回 CLARIFY / LEVEL，第二轮保留国家与 B1 条件，无业务数据时返回 EMPTY。
- 未安装或启动真实 Ollama，未下载或导入模型。你的权重是否兼容、实测性能与双语准确率，需在导入后按第 3、6、7 节验证。
