# Spring Boot 问候与聊天接口

基于 [Spring 官方 REST 示例](https://github.com/spring-guides/gs-rest-service) 的 Java 练习。原示例展示了如何把 HTTP 请求转换成 Java 方法调用，并把返回对象写成 JSON。这里修复了名字为空白时的显示问题，增加了聊天接口、可切换的回复方式和本地测试。

## 本地运行

在 Windows PowerShell 中进入本目录（含 pom.xml 和 mvnw.cmd），使用 JDK 21。首次运行需要联网下载依赖。

```powershell
.\mvnw.cmd test
.\mvnw.cmd spring-boot:run
```

保留运行窗口，在另一个 PowerShell 里试一试。

```powershell
$base = 'http://127.0.0.1:8080'
Invoke-RestMethod "$base/greeting?name=%20Ada%20"
$json = '{"message":"你好"}'
Invoke-RestMethod "$base/api/chat" -Method Post -ContentType 'application/json; charset=utf-8' -Body ([Text.Encoding]::UTF8.GetBytes($json))
```

| 请求 | 预期行为 |
| --- | --- |
| GET /greeting?name=%20Ada%20 | 返回递增编号和 Hello, Ada! |
| GET /greeting?name=%20%20 | 使用默认名字 World |
| POST /api/chat | 默认回显“收到：你好”，不会访问在线模型 |
| POST /api/chat 传入空白消息或缺少 message 字段 | HTTP 400 |

按 Ctrl+C 停止服务。编号保存在内存中，重启后重新计数。聊天接口只处理单条消息，不保存聊天记录。

## 可选的模型调用

默认使用 EchoChatService。开启 ai 配置后，AiChatService 使用 Spring AI 的 ChatClient 调用 OpenAI。确认费用后，在启动终端通过环境变量 OPENAI_API_KEY 和 OPENAI_MODEL 提供密钥和可用模型名，再执行以下命令。请勿提交密钥或保存密钥的文件。

```powershell
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=ai"
```

## 验证范围

GreetingControllerTests 覆盖 4 种名字输入，ChatControllerTests 覆盖正常、空白和缺失消息。AiChatServiceTests 启动本机模拟服务，检查模型请求和应答解析。测试不需要真实密钥，也不验证在线模型是否可用。
