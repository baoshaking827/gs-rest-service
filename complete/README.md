# 研读 · 论文问答与原文核对 v1.1.0

基于 [Spring REST 示例](https://github.com/spring-guides/gs-rest-service) 的多账号 Java 练习项目。默认可以离线检索论文、保存原文摘录、打开对应文件页。可选用 Spring AI 根据片段生成回答。普通聊天与论文库各自保存历史。

## v1.1.0 账号与数据隔离

只在本机回环地址运行。打开 [研读](http://127.0.0.1:18087/)，点“没有账号？立即注册”。用户名用 3 至 32 位英文字母、数字或下划线，统一小写。密码至少 15 个字符、至多 72 个 UTF-8 字节。使用独立练习密码。注册后自动登录。侧栏底部可以退出。当前不提供密码找回。

### 选择一种启动方式

- Windows 有 D 盘时，进入 `complete`，双击 `start-local.cmd` 启动 H2 版。数据库位于 `complete/.spring-chat-v11/history.mv.db`。项目放在 D 盘，`mvn-d.cmd` 将 Maven 仓库和构建临时目录也放在 D 盘。其他系统可在此目录执行 `./mvnw spring-boot:run`。
- 已初始化专用 MySQL 的电脑双击 `start-mysql.cmd`。使用 `127.0.0.1:33071/reader_v11`，不注册系统服务。结束时先在应用终端按 Ctrl+C，再双击 `stop-mysql.cmd`。
- 两种模式的账号、对话和文件相互独立，只运行一种。v1.0 的匿名库保留原样。请勿把旧库作为新库启动。需要旧数据时用旧版本查看，导出笔记，再向新版选定账号重新导入 PDF。

### 新电脑首次初始化专用 MySQL

仅适用于 Windows x64，需 JDK 21、D 盘和 MySQL 所需的 Visual C++ 运行环境。下载 [MySQL Community 8.4.13.1 Windows ZIP](https://cdn.mysql.com/Downloads/MySQL-8.4/mysql-8.4.13.1-winx64.zip)，核对 [官方签名](https://dev.mysql.com/doc/refman/8.4/en/checking-gpg-signature.html)。本次归档 SHA-256 为 `b96b13299bd0e74deaf543ae77d7aea5dac57bfae24ae30902d8899912a43382`。解压到 `D:\Database\MySQL`，保留顶层 mysql-8.4.13.1-winx64 文件夹。在 complete 运行一次以下命令。

```powershell
powershell.exe -ExecutionPolicy RemoteSigned -File .\windows\mysql.ps1 -Action Setup
```

仅对当前进程使用 RemoteSigned。已存在 reader11 目录时脚本拒绝覆盖。初始化为专用实例创建两份随机数据库凭据，用 Windows 当前用户的 DPAPI 保护，保存在仓库外的 reader11 文件夹，切勿上传。应用使用只具有本库增删改查权限的 reader_app。运行 `powershell.exe -ExecutionPolicy RemoteSigned -File .\windows\mysql.ps1 -Action Shell` 进入本机 MySQL 命令行，执行 `SHOW TABLES;` 检查八张表。用 `exit` 退出。备份应包含数据和可恢复的凭据，凭据文件不能直接换机解密。

### 在 PowerShell 7 登录接口

先在网页注册。在同一 PowerShell 窗口先运行下列代码，再执行后文各接口示例。切换账号时重新运行。勿将真实口令写到命令历史、截图或代码中。

```powershell
$auth = 'http://127.0.0.1:18087/api/auth'
$csrf = Invoke-RestMethod "$auth/csrf" -SessionVariable session
$cred = Get-Credential -Message '输入研读本机账号'
$body = @{username=$cred.UserName;password=$cred.GetNetworkCredential().Password} | ConvertTo-Json
try {
  Invoke-RestMethod "$auth/login" -WebSession $session -Method Post -Headers @{'X-CSRF-TOKEN'=$csrf.token} -Body $body -ContentType 'application/json; charset=utf-8'
} finally { Remove-Variable body,cred }
$csrf = Invoke-RestMethod "$auth/csrf" -WebSession $session
$reader = @{ WebSession=$session; Headers=@{'X-CSRF-TOKEN'=$csrf.token} }
Invoke-RestMethod "$auth/me" @reader
```

结束练习运行 `Invoke-RestMethod "$auth/logout" @reader -Method Post`。HTTP 401 需重新登录，403 请重新取得 CSRF 和 Cookie，404 表示目标不存在或不属于当前账号。

### 实现与限制

[Spring Security](https://docs.spring.io/spring-security/reference/servlet/exploits/csrf.html) 校验写请求的 CSRF 令牌。登录 Cookie 采用 HttpOnly、SameSite=Strict、路径 /api。JWT 有效期两小时，签名密钥每次启动重新生成。每次请求还查登录表，退出立即撤销该次登录。账号密码经 BCrypt 哈希。业务数据通过登录身份过滤，论文以账号和摘要联合去重。相同 PDF 在不同账号分别占用空间。详见 [验收方案与结果](acceptance/ACCOUNTS.md)。

登录只隔离应用内的账号。数据库文件、导出笔记及已打开的 PDF 仍需自行保护。没有公网 HTTPS、注册审批、限流或密码恢复，切勿开放公网或录入重要资料。

**v1.0 历史验收**　[逐题结果与局限](acceptance/RESULTS.md)　·　[复测步骤](#v100-验收与复现)　·　[版本变更](CHANGELOG.md)

## 第一次提问

1. 进入 `complete`，若选择 H2，使用 JDK 21 运行 `.\mvn-d.cmd spring-boot:run`，也可双击 `start-local.cmd`。升级前先停旧服务，备份用户目录的 `.spring-chat` 文件夹。首次构建需要网络。
2. 打开 [论文库](http://127.0.0.1:18087/papers.html)，注册或登录后导入 [MobileNet](https://arxiv.org/pdf/1704.04861)，选中这篇论文。已有文件可直接选中。
3. 在“论文问答”输入“宽度乘子有什么作用？”，将 `width multiplier thin network uniformly` 填入“原文检索词”。点“预览证据”先看原文，不调用模型也不保存。点“提问”获得本地摘录。点引文打开 PDF 第 4 页，核对第 3.3 节。点“本页文字”可高亮引文，“导出笔记”下载包含问题、回答与引用的文本文件。检索词留空时直接检索问题，没有自动翻译。
4. 按下文可选步骤启用模型。确认服务地址、资料权限和费用后，勾选“用模型回答”并提问。页面打开时默认不勾选。普通聊天在 ai 配置下会直接请求模型。
5. “问答记录”展示当前范围最近 20 条成功结果。选中单篇后可以删除，确认后会一并删除库中的 PDF、页文本、词条和该文的问答记录。保留磁盘上的源文件和普通聊天。重新导入不会找回旧记录。

当服务失败时，查看 HTTP 状态码。用“切换到本地摘录”关闭模型后需再点一次提问，不会自动重试。导出的文件会保留在下载目录，删除论文不影响已导出的文件。

### 请求和返回值

| 请求 | 行为 |
| --- | --- |
| POST /api/papers/evidence | 与 ask 使用相同的请求结构，返回 passages 和 characters，不调用模型、不写历史。提问时重新检索 |
| GET /api/papers/{id}/pages/{page}/text | 返回该文件页提取的 text，空白页为空字符串，不缓存 |
| POST /api/papers/ask | JSON 中 question 必填。可选 keywords、paperId、useModel。问题与检索词各限 300 个 UTF-16 单元，useModel 默认 false |
| GET /api/papers/answers?paperId=... | 按 id 倒序读取最多 20 条。省略 paperId 时查询全部 |
| DELETE /api/papers/{id} | 成功返回 204，论文已不存在返回 404 |

以下 PowerShell 7 示例假定已从网页导入并命名为 MobileNet.pdf。先用本地摘录核对页码。

```powershell
$base = 'http://127.0.0.1:18087/api/papers'
$papers = Invoke-RestMethod @reader $base
$paper = $papers | Where-Object fileName -eq 'MobileNet.pdf' | Select-Object -First 1
if (!$paper) { throw '请先导入 MobileNet.pdf 或调整文件名' }
$ask = @{
  question = '宽度乘子有什么作用？'
  keywords = 'width multiplier thin network uniformly'
  paperId = $paper.id
  useModel = $false
}
$result = Invoke-RestMethod @reader "$base/ask" -Method Post -Body ($ask | ConvertTo-Json) -ContentType 'application/json; charset=utf-8'
$result.status
$result.entry.citation
Invoke-RestMethod @reader "$base/answers?paperId=$($paper.id)"
```

- 成功时 status 为 `ok`，entry 包含 question、keywords、mode、answer、citation 和 createdAt。extract 直接保留引用原文，model 给出模型回答。citation 由服务端填写 paperId、fileName、page 和 excerpt。
- 匹配不足或模型表示没有依据时，返回 HTTP 200、`insufficient` 和空 entry。400 表示输入不合规，404 表示指定论文不存在，409 表示保存前无法复核原页，502 表示模型调用失败或输出未通过校验，503 表示未启用模型，504 表示超时。失败和拒答均不写记录。

### 片段如何成为引用

[PaperQaService](src/main/java/com/example/restservice/PaperQaService.java) 复用第三周的排序。最佳页命中不同检索词的比例至少为 2/3。只保留首篇论文中与最佳页同分的前 3 个片段。优先取覆盖命中范围的完整句子，边界不全时用原窗口。比较问题只有一个数值时会尝试保留同页紧随其后的数值。每段最多 220 个 UTF-16 单元，片段合计最多 660，不含问题、系统指令和 JSON 结构。全部论文模式仍只给出一处引用，可选单篇消除歧义。

[模型调用](src/main/java/com/example/restservice/AiChatService.java) 在事务外进行。只发送系统规则、问题和带编号的片段，应用不会额外附上文件名、文件标识、聊天记录或 PDF。模型应返回 `{"source":1,"answer":"回答"}` 或 `{"source":0}`。服务端校验字段、编号、长度、部分常见伪引用和数字，再由 [PaperAnswerRepository](src/main/java/com/example/restservice/PaperAnswerRepository.java) 在短事务中锁定对应页。只有提取文本包含引文才写入 paper_answer。复合外键及级联删除避免孤立记录。

[QuantityGuard](src/main/java/com/example/restservice/QuantityGuard.java) 核对部分显式询问的计量单位，以及回答中的数字、正负号和常见单位。不做跨单位换算，可能漏判或错拒。原文匹配能核对引文出处，无法证明回答语义正确。模型可能误读数字含义、遗漏条件或受到论文中指令的影响。离线摘录仅说明文字匹配。请点击引文核对上下文。

## 检索论文

1. 按下方步骤启动。用 Edge 进入 [论文检索](http://127.0.0.1:18087/papers.html)，也可以从问答笔记侧栏进入。窄屏点左上角菜单切换论文。
2. 点“导入 PDF”选择本机可信文件。限单文件 12 MiB、1 至 200 页、最多 100 万个 UTF-16 单元和 10 万条词页关联。空文件、加密文件、损坏文件和没有可检索文字的扫描件会提示原因。没有 OCR。
3. 在“全部论文”或单篇范围内用原文语言输入问题。试用 [MobileNets](https://arxiv.org/abs/1704.04861) 的 `width multiplier thin a network uniformly`。点第一条片段，核对 PDF 文件第 4 页，可前后翻页或打开原件。
4. 重复导入相同字节的文件将复用首次导入的名称和索引。重启后，原件和页码仍在数据库中。

| 请求 | 行为 |
| --- | --- |
| POST /api/papers | multipart 字段 file，返回 paper 和 duplicate |
| GET /api/papers | 按导入时间倒序列出论文元数据 |
| GET /api/papers/search?q=...&paperId=... | q 为 1 至 300 个 UTF-16 单元，paperId 可省略，最多返回 8 张候选页的片段 |
| GET /api/papers/{id}/pages/{page} | 从 1 开始的文件页，按需生成 PNG 预览 |
| GET /api/papers/{id}/pdf | 返回原始 PDF，浏览器可在链接后加 `#page=4` |

在放有 MobileNet.pdf 的目录运行以下 PowerShell 7 命令。最后一行给出可以在 Edge 打开的地址。

```powershell
$base = 'http://127.0.0.1:18087/api/papers'
$file = Get-Item .\MobileNet.pdf
$r = Invoke-RestMethod @reader $base -Method Post -Form @{file=$file}
$r.duplicate
$q = [uri]::EscapeDataString('width multiplier thin a network uniformly')
$hits = Invoke-RestMethod @reader "$($base)/search?q=$q"
$hits[0] | Format-List fileName, page, snippet, matches
$url = "$base/$($hits[0].id)/pdf#page=$($hits[0].page)"
$url
```

### 实现与边界

[PaperService](src/main/java/com/example/restservice/PaperService.java) 用 SHA-256 标识文件，先查重，再通过 [Apache PDFBox 3.0.8](https://pdfbox.apache.org/download.html) 逐页抽取文字，保留空白页位置。解析完成后，[PaperRepository](src/main/java/com/example/restservice/PaperRepository.java) 在一个事务内写入 paper、paper_page、paper_term。三张表由 [schema.sql](src/main/resources/schema.sql) 增量创建，原聊天表不变。

[PaperSearch](src/main/java/com/example/restservice/PaperSearch.java) 将连续汉字拆成相邻双字词，英文数字串按小写匹配，过滤常见虚词。用倒排索引定位候选页，优先返回 220 个 UTF-16 单元窗口内命中不同问题词最多、跨度最短的片段。并列按文件名、文件标识和页码排序。没有匹配就返回空列表。单独使用原文检索时不会翻译、匹配同义词或调用模型。跨栏文本、公式与少数字形可能有提取误差，须对照原页。

仅供小型本机论文库使用。候选页在内存中排序，PDF 解析没有独立沙箱。原件与文本以明文保留在本机库，删除论文前请确认是否需要保留关联问答。请只导入你有权使用的可信文件，保护数据库，升级前停服备份。

## 本地运行

Windows 用户可双击本目录的 `start-local.cmd` 启动本地回显模式。若想先运行测试，在 PowerShell 中进入本目录（含 pom.xml 和 mvnw.cmd），使用 JDK 21 逐行运行以下命令。首次运行需要联网下载依赖。

```powershell
.\mvn-d.cmd test
.\mvn-d.cmd spring-boot:run
```

保留运行窗口，打开 [本机问答页面](http://127.0.0.1:18087/)。试发两条消息，新建另一条对话，然后按 Ctrl+C 停止服务。重新启动后，在左侧选第一条对话，检查两条消息是否都还在。手机宽度下点左上角菜单打开历史栏。

也可以在另一个 PowerShell 里直接测试接口。

```powershell
$base = 'http://127.0.0.1:18087'
Invoke-RestMethod @reader "$base/greeting?name=%20Ada%20"
$json = '{"message":"你好"}'
$first = Invoke-RestMethod @reader "$base/api/chat" -Method Post -ContentType 'application/json; charset=utf-8' -Body ([Text.Encoding]::UTF8.GetBytes($json))
$first
$next = @{message='接着说'; conversationId=$first.conversationId} | ConvertTo-Json
Invoke-RestMethod @reader "$base/api/chat" -Method Post -ContentType 'application/json; charset=utf-8' -Body ([Text.Encoding]::UTF8.GetBytes($next))
Invoke-RestMethod @reader "$base/api/conversations/$($first.conversationId)/turns?limit=10"
```

| 请求 | 预期行为 |
| --- | --- |
| GET /greeting?name=%20Ada%20 | 返回递增编号和 Hello, Ada! |
| GET /greeting?name=%20%20 | 使用默认名字 World |
| POST /api/chat | 返回 answer 和 conversationId。省略编号会新建会话，传入已存在的编号会追加问答 |
| POST /api/chat 传入空白消息或缺少 message 字段 | HTTP 400 |
| GET /api/conversations?offset=0&limit=20 | 按最近更新时间倒序获取会话摘要 |
| GET /api/conversations/{id}/turns?limit=20 | 问答按编号倒序返回，取本页最小编号作为下一页的 before 参数 |
| DELETE /api/conversations/{id} | 删除整个会话和关联问答，成功返回 204。不存在的会话返回 404 |

消息上限为 4000 个 UTF-16 代码单元，分页条数范围为 1 至 100。问候接口的计数器仍保存在内存中。

## 数据和使用边界

默认 H2 库与 MySQL 分开，测试使用独立 H2 内存库。以下环境变量仅用于自行准备的全新 MySQL 库。专用实例直接使用 start-mysql.cmd。

可选 MySQL 8 模式需要预先建立一个空的 utf8mb4 数据库，提供有建表和读写权限的专用账号。仅在本机终端设置环境变量。以下例子使用 PowerShell 7。

```powershell
$env:CHAT_MYSQL_URL = 'jdbc:mysql://127.0.0.1:3306/research_chat'
$env:CHAT_MYSQL_USER = Read-Host '数据库用户名'
$env:CHAT_MYSQL_PASSWORD = Read-Host '数据库密码' -MaskInput
.\mvn-d.cmd spring-boot:run "-Dspring-boot.run.profiles=mysql"
```

两种数据库的数据各自独立。使用 mysql,ai 可同时启用 MySQL 和模型。停止服务后关闭终端以清除本次设置的环境变量。

## 可选的模型调用

默认启动时普通聊天回显，论文问答仅用本地摘录。使用 ai 配置前请停止原服务。下面给出本次实测的 Windows x64 本地方案。模型和运行程序均不随仓库提供，无需付费密钥。

1. 从 [llama.cpp b13852](https://github.com/ggml-org/llama.cpp/releases/tag/b13852) 下载 `llama-b13852-bin-win-cpu-x64.zip`，解压到单独的文件夹，保留 DLL。下载 [Qwen2.5-1.5B-Instruct 的 Q4_K_M 权重](https://huggingface.co/Qwen/Qwen2.5-1.5B-Instruct-GGUF/blob/91cad51170dc346986eccefdc2dd33a9da36ead9/qwen2.5-1.5b-instruct-q4_k_m.gguf) 到 llama-server.exe 所在目录，权重约 1.12 GB。
2. 用 `Get-FileHash 文件路径` 核对 SHA-256。此版本 ZIP 为 `D3D98DDA9616EC12AE3DA1640E3B677A84C7945A8C1B79FCD5B937A61E8969D8`，GGUF 为 `6A1A2EB6D15622BF3C96857206351BA97E1AF16C30D7A74EE38970E434E9407E`。不同版本需重新核对发布方的摘要。
3. 在模型目录打开第一个 PowerShell 窗口，执行以下单行命令。保持窗口打开。

```powershell
.\llama-server.exe -m .\qwen2.5-1.5b-instruct-q4_k_m.gguf -c 4096 -np 1 --host 127.0.0.1 --port 18410 -t 6 --temp 0 --seed 42 -ngl 0 -a paper-local
```

4. 在项目的 `complete` 目录打开第二个 PowerShell 窗口。以下占位值仅供本地模型使用。本机推理地址必须与上一步端口一致。

```powershell
$env:CHAT_BASE_URL = 'http://127.0.0.1:18410/v1'
$env:OPENAI_API_KEY = 'local-test'
$env:OPENAI_MODEL = 'paper-local'
.\mvn-d.cmd spring-boot:run "-Dspring-boot.run.profiles=ai"
```

刷新论文库，勾选“用模型回答”再提问。结束时依次在第二、第一窗口按 Ctrl+C 后关闭窗口。若改用默认在线地址，请另开终端，仅在本机通过环境变量配置可用的 OPENAI_API_KEY 和 OPENAI_MODEL，确认资料权限与成本。不要提交密钥或数据库。论文问答请求设置 temperature 为 0、max_completion_tokens 为 384，服务需支持这两个参数。普通聊天沿用原有配置。

## v1.0.0 验收与复现

[逐题对照、失败样本和耗时](acceptance/RESULTS.md)　·　[固定题集](acceptance/cases.json)　·　[判分协议](acceptance/PROTOCOL.md)

以下是 v1.0.0 历史成绩。自动化测试 48 项全部通过。五篇论文 20 道题，AI 逐题审阅的首轮结果为有依据 13/15、正确拒答 5/5，修复后原题复测为 14/15、5/5。独立人工复核尚未完成。未覆盖开放域问答。第 3 题的方向信息仍不够明确。

1. 在干净的 `complete` 目录执行 `.\mvn-d.cmd package`。用上一节的第一个终端启动本机 paper-local 模型。无需另开 Java 服务。
2. 在第二个终端运行下列 PowerShell 7 命令。可用 Python 3.10 及以上版本，脚本只依赖标准库。首次使用 `--fetch` 获取五篇公开论文并核对 SHA-256。如果下载失败，按题集中的 arXiv 版本将 PDF 存为相应的英文名，例如 BERT.pdf，放入 papers 目录。
3. 脚本启动独立的临时 H2 实例并在结束时关闭。测试不会访问日常论文库。保留输出 JSON，复测换新文件名。若已有五份 PDF，去掉 `--fetch` 即可离线复测。

```powershell
$lab = Join-Path $env:TEMP 'paper-v1-check'
$jar = '.\target\rest-service-complete-1.1.0.jar'
$out = Join-Path $lab ('run-' + [guid]::NewGuid() + '.json')
python .\acceptance\run.py --jar $jar --papers "$lab\papers" --fetch --out $out
(Get-Content $out -Raw | ConvertFrom-Json).summary
```

`structural` 只代表技术检查通过的数量。按 cases.json 的 expected 和 pages 检查回答是否完整、方向是否正确以及引文是否能支持整条结论。不要把 structural 当作答对数量。下列脚本已适配 v1.1 登录。复现原三轮时请使用 v1.0.0-rc.1 的脚本和相应旧版 JAR。脚本不会修改已有结果文件。

### 五分钟演示

在已准备好模型和公开样本的机器上，先预览 MobileNet 的证据，点击提问后核对文件页、切换本页文字并导出笔记。再试一个文中没有的指标。重启后从历史打开引文。最后停止模型展示故障提示，改用本地摘录。用临时数据库演示删除，避免影响日常笔记。

### 第四周的开发样本

在 Windows、JDK 21、Maven Wrapper、H2 文件库和 Edge 159 上从 Git 导出干净源码，执行 `.\mvn-d.cmd package`。此处记录 v0.4.0 的结果，共 36 项测试通过，失败、错误、跳过均为 0。在 v1.0.0 运行下面的命令可检查问答、计量单位和本地 HTTP 模型测试，无需下载权重和论文。

```powershell
.\mvn-d.cmd test "-Dtest=PaperQaTests,QuantityGuardTests,AiChatServiceTests"
```

本次用上文的本地模型和以下三份公开 PDF，核对数据库保存的原文、Edge 跳转的文件页和回答含义。中文提问时另填表中的英文检索词，英文题直接沿用第三周的问题。

| 论文与文件页 | 中文问题 | 原文检索词 | 本次回答要点 |
| --- | --- | --- | --- |
| [ResNet 第 4 页](https://arxiv.org/pdf/1512.03385#page=4) | 做尺度增强时，图像短边如何采样？ | shorter side scale augmentation | 短边在 [256, 480] 范围随机采样 |
| [MobileNet 第 4 页](https://arxiv.org/pdf/1704.04861#page=4) | 宽度乘子有什么作用？ | width multiplier thin network uniformly | 均匀缩小各层宽度 |
| [YOLO 第 3 页](https://arxiv.org/pdf/1506.02640#page=3) | 作者为什么采用误差平方和？ | sum-squared error output model | 易于优化 |

3 道题的中英文版本均指向预期文件页。查询 `antenna gain` 没有匹配，沿用 ResNet 检索词追问“训练的耗电量是多少？”也返回证据不足。开发中用这些题调试过，结果仅用于演示。早期测试中模型曾复述问题或把表头拼进回答。本版拒绝逐字复述，优先取完整句子。YOLO 的 220 单元窗口仍含半句，建议对照 PDF。后续 20 题结果见上文。

在隔离库验证了空库建表、第三周测试库副本升级、重复导入、窄屏 390 像素、问答回看与翻页。重启恢复 7 条论文记录，删除 MobileNet 后剩 4 条，普通聊天保留，重新导入不会恢复旧问答。模型端口不可用时返回 502、记录数不变，仍可切换本地摘录。未实测 MySQL、在线付费服务或 Gradle 构建。

### 第三周的原文检索基线

使用 Windows、JDK 21、隔离 H2 文件库和无头 Edge 159 实测。先独立核对 PDF 页码，再在同一个库内查询，点击首条片段。表中预期和实测均指文件页。

| 测试论文 | 原始问题 | 核对短语 | 预期 / 实测 |
| --- | --- | --- | --- |
| [ResNet](https://arxiv.org/pdf/1512.03385) | How is the shorter side sampled for scale augmentation? | scale augmentation | 4 / 4 |
| [MobileNet](https://arxiv.org/pdf/1704.04861) | How does the width multiplier thin a network uniformly? | width multiplier | 4 / 4 |
| [YOLO](https://arxiv.org/pdf/1506.02640) | Why use sum-squared error in the output of the model? | sum-squared error | 3 / 3 |

导入三篇后共 31 页、8,667 条词页关联。实测同一 PDF 换名不会重复导入，超限请求返回 413，空文件、伪文件、截断 PDF 和无文字图形 PDF 返回 400。已检查桌面和 390 像素窄屏、单篇筛选、原件字节、点击预览、前后翻页、空结果、服务重启后恢复三篇论文和两轮聊天。用独立 PDF 渲染器逐页对比，三个预览均最接近目标页。个别字体出现 Unicode 映射警告。三个例题仅用于功能冒烟测试，不能推断一般检索准确率。

学习顺序与后续目标见 [项目路线图](ROADMAP.md)。
