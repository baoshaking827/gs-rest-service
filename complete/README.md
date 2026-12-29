# 研读 · 问答笔记 v0.2.0

从 [Spring 官方 REST 示例](https://github.com/spring-guides/gs-rest-service) 扩展的单用户 Java 后端练习。本版可以在浏览器中创建对话、追加问答、回看和删除记录。默认本地回显，启用 ai 后才会请求模型。界面保存历史记录，模型每次只收到本轮问题。论文上传、检索和页码引用见 [下一步与完工标准](ROADMAP.md)。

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

Maven 测试共 13 项。除原有问候、聊天和本地模拟模型测试外，HistoryTests 和 FailedReplyTests 覆盖会话分离、游标分页、删除、参数边界和回复失败。还通过 Edge 测试了文件库重启恢复和窄屏删除。MySQL 配置及真实模型调用尚未联调。

想读懂代码，可以从 [第二周实操和验收清单](ROADMAP.md) 开始。
