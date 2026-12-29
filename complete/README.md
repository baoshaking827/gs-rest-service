# 研读 · 论文检索与问答笔记 v0.3.0

基于 [Spring REST 示例](https://github.com/spring-guides/gs-rest-service) 的单用户 Java 项目。可以导入论文、按问题查原文并定位文件页。问答笔记保留本地回显和历史记录。论文检索独立运行，无需模型密钥。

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
$r = Invoke-RestMethod $base -Method Post -Form @{file=$file}
$r.duplicate
$q = [uri]::EscapeDataString('width multiplier thin a network uniformly')
$hits = Invoke-RestMethod "$($base)/search?q=$q"
$hits[0] | Format-List fileName, page, snippet, matches
$url = "$base/$($hits[0].id)/pdf#page=$($hits[0].page)"
$url
```

### 实现与边界

[PaperService](src/main/java/com/example/restservice/PaperService.java) 用 SHA-256 标识文件，先查重，再通过 [Apache PDFBox 3.0.8](https://pdfbox.apache.org/download.html) 逐页抽取文字，保留空白页位置。解析完成后，[PaperRepository](src/main/java/com/example/restservice/PaperRepository.java) 在一个事务内写入 paper、paper_page、paper_term。三张表由 [schema.sql](src/main/resources/schema.sql) 增量创建，原聊天表不变。

[PaperSearch](src/main/java/com/example/restservice/PaperSearch.java) 将连续汉字拆成相邻双字词，英文数字串按小写匹配，过滤常见虚词。用倒排索引定位候选页，优先返回 220 个 UTF-16 单元窗口内命中不同问题词最多、跨度最短的片段。并列按文件名、文件标识和页码排序。没有匹配就返回空列表。不会翻译、理解同义词或向模型发送论文。跨栏文本、公式与少数字形可能有提取误差，须对照原页。

仅供单用户小型本机论文库使用。候选页在内存中排序，PDF 解析没有独立沙箱。原件与文本以明文保留在本机库，目前没有删除论文的界面。请只导入你有权使用的可信文件，保护数据库，升级前停服备份。

## 本地运行

Windows 用户可双击本目录的 `start-local.cmd` 启动本地回显模式。若想先运行测试，在 PowerShell 中进入本目录（含 pom.xml 和 mvnw.cmd），使用 JDK 21 逐行运行以下命令。首次运行需要联网下载依赖。

```powershell
.\mvnw.cmd test
.\mvnw.cmd spring-boot:run
```

保留运行窗口，打开 [本机问答页面](http://127.0.0.1:18087/)。试发两条消息，新建另一条对话，然后按 Ctrl+C 停止服务。重新启动后，在左侧选第一条对话，检查两条消息是否都还在。手机宽度下点左上角菜单打开历史栏。

也可以在另一个 PowerShell 里直接测试接口。

```powershell
$base = 'http://127.0.0.1:18087'
Invoke-RestMethod "$base/greeting?name=%20Ada%20"
$json = '{"message":"你好"}'
$first = Invoke-RestMethod "$base/api/chat" -Method Post -ContentType 'application/json; charset=utf-8' -Body ([Text.Encoding]::UTF8.GetBytes($json))
$first
$next = @{message='接着说'; conversationId=$first.conversationId} | ConvertTo-Json
Invoke-RestMethod "$base/api/chat" -Method Post -ContentType 'application/json; charset=utf-8' -Body ([Text.Encoding]::UTF8.GetBytes($next))
Invoke-RestMethod "$base/api/conversations/$($first.conversationId)/turns?limit=10"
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

本地数据库文件位于用户主目录的 `.spring-chat/history.mv.db`，测试默认用 H2 内存库。记录以明文存储。当前没有用户登录，能访问本机接口的人都能读写这些记录。请只用于本机练习，避免输入真实的敏感资料，不要开放到公网。

可选 MySQL 8 模式需要预先建立一个空的 utf8mb4 数据库，提供有建表和读写权限的专用账号。仅在本机终端设置环境变量。以下例子使用 PowerShell 7。

```powershell
$env:CHAT_MYSQL_URL = 'jdbc:mysql://127.0.0.1:3306/research_chat'
$env:CHAT_MYSQL_USER = Read-Host '数据库用户名'
$env:CHAT_MYSQL_PASSWORD = Read-Host '数据库密码' -MaskInput
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=mysql"
```

两种数据库的数据各自独立。使用 mysql,ai 可同时启用 MySQL 和模型。停止服务后关闭终端以清除本次设置的环境变量。

## 可选的模型调用

默认使用 EchoChatService。开启 ai 配置后，AiChatService 使用 Spring AI 的 ChatClient 调用 OpenAI。确认费用后，在启动终端通过环境变量 OPENAI_API_KEY 和 OPENAI_MODEL 提供密钥和可用模型名，再执行以下命令。请勿提交密钥或保存密钥的文件。

```powershell
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=ai"
```

## 验证范围

使用 JDK 21 和 Maven Wrapper 运行 `.\mvnw.cmd test`。原 13 项和 [PaperTests](src/test/java/com/example/restservice/PaperTests.java) 的 10 项测试均通过。单跑 `.\mvnw.cmd test "-Dtest=PaperTests"` 会在独立的 H2 内存库生成测试文件，无需下载论文。

使用 Windows、JDK 21、隔离 H2 文件库和无头 Edge 159 实测。先独立核对 PDF 页码，再在同一个库内查询，点击首条片段。表中预期和实测均指文件页。

| 测试论文 | 原始问题 | 核对短语 | 预期 / 实测 |
| --- | --- | --- | --- |
| [ResNet](https://arxiv.org/pdf/1512.03385) | How is the shorter side sampled for scale augmentation? | scale augmentation | 4 / 4 |
| [MobileNet](https://arxiv.org/pdf/1704.04861) | How does the width multiplier thin a network uniformly? | width multiplier | 4 / 4 |
| [YOLO](https://arxiv.org/pdf/1506.02640) | Why use sum-squared error in the output of the model? | sum-squared error | 3 / 3 |

导入三篇后共 31 页、8,667 条词页关联。实测同一 PDF 换名不会重复导入，超限请求返回 413，空文件、伪文件、截断 PDF 和无文字图形 PDF 返回 400。已检查桌面和 390 像素窄屏、单篇筛选、原件字节、点击预览、前后翻页、空结果、服务重启后恢复三篇论文和两轮聊天。用独立 PDF 渲染器逐页对比，三个预览均最接近目标页。个别字体出现 Unicode 映射警告。三个例题仅用于功能冒烟测试，不能推断一般检索准确率。

本次没有联调真实 MySQL、在线模型或运行 Gradle 构建。学习顺序与后续目标见 [项目路线图](ROADMAP.md)。
