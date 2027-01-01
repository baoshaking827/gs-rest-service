# 从问答笔记到论文问答助手

## v1.1.0 本机多账号

注册、登录和退出，按账号隔离聊天与论文。H2 与 MySQL 已分开验证。参考 [验收记录](acceptance/ACCOUNTS.md)。后续按计划研究流式输出、混合检索与多论文比较。本阶段不使用 Docker。

## v1.0 的验收场景

拿一篇带文字层的公开论文，上传后提问“作者用哪些指标评价模型”。系统给出回答、原文片段和准确的 PDF 文件页码。再问一个文中没有报告的数据，系统能说明证据不足。重启后还能打开这次对话，重新核对引用。

v1.0 为单人练习。第一版只支持可提取文字的 PDF。扫描件应给出提示。OCR、微服务和大规模部署留到出现实际需求时再考虑。

## 第二周如何读懂当前代码

1. 运行 [README 中的示例](README.md)，观察第一次响应的 conversationId。再发一次带相同编号的请求，你会在同一会话下看到两轮问答。
2. 从 [ChatController](src/main/java/com/example/restservice/ChatController.java) 的 chat 方法开始读。请求先经过输入检查，再由 ChatService 回答，最后才调用 saveTurn。用 IDEA 在这三处打断点。
3. 对照 [schema.sql](src/main/resources/schema.sql) 和 [ConversationRepository](src/main/java/com/example/restservice/ConversationRepository.java)。一个会话对应多条问答。一轮的问和答放在同一行。新会话与首轮问答在一个事务里写入，中途发生数据库异常时一起回滚。
4. 给同一会话发三条消息。先取最新两条，再用返回的最小编号作为 before 获取更早消息。观察联合索引 (conversation_id, id) 如何对应查询中的等值条件和范围条件。会话列表按更新时间做偏移分页，问答记录按编号做游标分页。
5. 运行下面的测试。尝试解释为何模型调用放在事务外，以及用户等待答案时删除会话会怎样。数据库操作前再次检查会话并加行锁，防止已删除的会话被新回答恢复。

```powershell
.\mvnw.cmd test "-Dtest=HistoryTests,FailedReplyTests"
```

**自己的第一个改动**　把网页每页问答条数临时改成 2。在同一会话发送 3 条消息，然后从历史列表重新打开。确认先显示后两条，点“查看更早的消息”后补齐第一条，没有重复。解释 [chat.js](src/main/resources/static/chat.js) 中为何多请求一条记录。

## 第三周如何跟踪论文检索

1. 跟着 [README](README.md) 导入一篇有文字层的论文。看 PaperController 如何接收 file，再看 PaperService.upload 如何查重和提取各页。
2. 依次看 schema.sql 和 PaperRepository.save。理解为什么先解析、后开事务，以及如何用复合外键阻止词条指向不存在的页。
3. 看 PaperSearch.tokenize 和 bestHit，手动比较只有重复词的页和多个不同关键词密集出现的页。用 paperId 切换检索范围。
4. 对照 static/papers.js 的 lookup 和 showPage，确认显示页码从 1 开始，PDFBox 渲染下标从 0 开始。
5. 运行 PaperTests，解释并发去重、空白页和写到一半失败时的断言。三篇论文的检索结果见 README，后续问答结果见第五周记录。

## 第四周如何核对回答

1. 按 [README](README.md) 用同一篇 MobileNet 先做原文检索，再用中文提问和英文检索词获取摘录。理解 keywords 只负责找原文。
2. 跟踪 [PaperQaService](src/main/java/com/example/restservice/PaperQaService.java) 的 ask、shortlist、excerpt、validate。在调试器中比较命中页、发给模型的编号和最终文件页。
3. 查看 [AiChatService](src/main/java/com/example/restservice/AiChatService.java) 如何分开发送规则和待分析数据。可用本机模型复现 README 的例题。更换论文范围不会自动调用模型。
4. 阅读 [PaperAnswerRepository](src/main/java/com/example/restservice/PaperAnswerRepository.java) 和 schema.sql。解释为何模型在事务外调用、保存前重新查页，以及删除论文时问答记录如何清理。
5. 运行 [PaperQaTests](src/test/java/com/example/restservice/PaperQaTests.java)，重点调试越界编号、错误数字、文中没写和模型等待期间论文被删除四种分支。用临时库演示重启、删除、重新导入。

## 第五周如何独立复核

1. 按 [README](README.md) 运行 v1.0.0。先在论文问答预览证据，再开启模型作答。点击引文，切换本页文字，观察原句与上下文。最后导出笔记。
2. 看 [QuantityGuard](src/main/java/com/example/restservice/QuantityGuard.java) 与 PaperQaService，比较无法匹配计量单位、模型主动拒答、接口失败三种情况。
3. 对照 [预先固定的题集](acceptance/cases.json) 和 [逐题记录](acceptance/RESULTS.md)。重点复核 Q03 的外推方向、Q11 的双项答案、Q16 和 Q17 的单位。程序只检查结构，人工评定必须另行记录。
4. 若要改算法，先保留本次报告。另准备没有参与开发的题目，覆盖跨语言、多个相似论文、单位换算和跨页证据。当前同题复测不可当成独立盲测。

## 版本里程碑

| 版本 | 要完成的工作 | 可以现场验证的结果 |
| --- | --- | --- |
| v0.2.0 | 已完成。会话持久化、查看、删除、回显页面 | 关闭并重启应用，仍能找到刚才的对话 |
| v0.3.0 | 已完成。导入 PDF，逐页提取文本并保留页码，按问题检索原文 | 用 3 篇论文检查检索结果，点击片段能定位到 PDF 文件页。重复导入不会重复建索引 |
| v0.4.0 | 已完成。只把相关片段送入模型，验证引用与原文一致，限制上下文长度 | 能回答有证据的问题，查不到时说明依据不足。删除论文后不再检索它的内容 |
| v1.0.0 | 已完成代码、固定题集、复现实验和演示 | 48 项测试通过。首轮 13/15、复测 14/15，均拒答 5/5。独立人工复核待完成 |

## 建议的停止条件

以下是 v1.0 的独立验收目标。第四周的三组调试题不计入验收。先手工标注 20 道题，题目和标准答案在调参前固定。用另一组题目调试，避免只对演示题有效。

- 15 道能在论文中找到答案的问题，至少 12 道同时满足回答正确、引用页码正确、片段能够支撑结论。由人逐条检查。
- 5 道论文没有依据的问题全部明确说明证据不足。任何虚构页码或引文都先修复。
- 记录一次改进前后的检索命中率、端到端耗时、中位数、慢请求和失败原因。报告机器配置、模型、题目数量和运行方式。小样本结果只代表这一组测试。
- 换一个空目录按 README 可以启动。能展示正常回答、证据不足、历史恢复和模型失败时的提示。真实模型至少联调一次，若在简历中写 MySQL，也要用实库跑通读写。
- 能在 5 分钟内完成演示，并解释一次失败、一个数据库设计选择和一次有数据支持的改进。把代码中来自 Spring 示例的部分和自己的工作分开说明。

达标后打 v1.0.0 标签，记录已知限制，开始准备面试。只有测量结果说明存在瓶颈时，再考虑 Redis、向量数据库或其他额外组件。
