# 知栈 KnowStack

基于 Java 的知识库系统（RAG 引擎模块：know-engine）。

## 技术栈

| 分类 | 技术 | 说明 |
|---|---|---|
| 语言/框架 | Java 21 + Spring Boot 3.5 | 虚拟线程、Record 模式匹配 |
| AI 框架 | LangChain4j 1.11.0 | RAG 管道、AI Services、流式对话 |
| LLM | DeepSeek `deepseek-chat` | 意图识别、查询改写、路由决策、流式生成 |
| 向量存储 | Elasticsearch | KNN / 全文 / 混合检索 |
| 图数据库 | Neo4j + APOC | Text2Cypher 实体关系查询 |
| 关系数据库 | MySQL + MyBatis-Plus | 业务数据 + Text2SQL 结构化查询 |
| 对象存储 | MinIO | 文档文件存储 |
| 缓存 | Redis + Redisson | 同一文档的异步索引构建与手动切分互斥 |
| Reranking | BGE-RERANKER (ONNX Runtime) | 进程内本地推理，零网络开销 |
| Embedding | Yoga Ollama `qwen3-embedding:4b` | 1024 维向量；旧 1536 维索引需重建 |
| 文件解析 | MinerU (PDF)、Apache Tika、EasyExcel | 多格式文档解析 |
| 任务调度 | XXL-Job 2.4 | 补偿任务定时触发 |
| 响应式 | Project Reactor | SSE 流式推送、非阻塞调度 |
| 连接池 | Druid | SQL 监控、慢查询检测 |

## 代码结构

```
know-engine/
├── ai/           # AI 能力层：Memory 配置、意图枚举、意图识别、通用对话、Prompt 路由、标题摘要
├── chat/         # 对话管理层：会话/消息实体与接口、RAG 管道编排
├── config/       # 全局配置：线程池、自动填充、MyBatis-Plus 插件、XXL-Job 执行器
├── document/     # 知识文档管理层：MinIO、文档状态、切片、事件、补偿任务
├── infra/        # 基础设施：JSON 工具、分布式锁注解 + AOP、雪花 ID
└── rag/          # RAG 检索增强层：ES/Neo4j 配置、查询改写、三源路由、检索、Rerank、切片器
```

## 依赖服务（家庭服务器，经 ZeroTier 访问）

| 服务 | 位置 | 地址 | 凭据来源 |
|---|---|---|---|
| MySQL 8.4.7 | T480s（10.244.0.111）`1Panel-mysql-qEJL` | 3306 / 库 `knowstack` | `MYSQL_PASSWORD` |
| Redis（Dify 共用，db2） | T480s `docker-redis-1` | 6379 | `REDIS_PASSWORD` |
| Elasticsearch 8.19.10（IK） | T480s `elasticsearch` | 9200 | 无认证 |
| Neo4j 5.22-community | T480s `neo4j` | bolt 7687 | `NEO4J_PASSWORD` |
| XXL-Job Admin 2.4.2 | T480s `xxl-job-admin` | 28080 | accessToken: default_token |
| MinIO | debian（10.244.0.102）`1Panel-minio-tKMN` | 9000（API）/ 9001（控制台） | `MINIO_ACCESS_KEY`/`MINIO_SECRET_KEY` |
| MinerU 4.1.5 | Yoga（10.244.0.110） | HTTP 8000 `/v1/tasks` | `document/service/MineruClient` 接入 PDF/Word → ZIP 转换 |
| Ollama Embedding | Yoga（10.244.0.110） | HTTP 11434 `/v1/embeddings` | 无认证，ZeroTier 内网 |
| DeepSeek API | 公有云 | `https://api.deepseek.com/v1` | `DEEPSEEK_API_KEY` |

本机开发：复制凭据到 `src/main/resources/application-local.yml`（已 gitignore），再 `mvn spring-boot:run`。

macOS 开发时先确认 `mvn -v` 使用 JDK 21；若系统启用了 SOCKS 代理，需让本地与 ZeroTier 网段直连，避免 MySQL 握手时报 `Communications link failure` / `EOFException`：

```sh
export JAVA_HOME=$(/usr/libexec/java_home -v 21)
export PATH="$JAVA_HOME/bin:$PATH"
mvn spring-boot:run '-Dspring-boot.run.jvmArguments=-DsocksNonProxyHosts=localhost|127.*|[::1]|10.244.* -Dhttp.nonProxyHosts=localhost|127.*|[::1]|10.244.*'
```

IDEA 的 `KnowEngineApplication` 运行配置同样使用 JDK 21，并在 VM options 中设置 `-DsocksNonProxyHosts=localhost|127.*|[::1]|10.244.* -Dhttp.nonProxyHosts=localhost|127.*|[::1]|10.244.*`，修改后重启应用。前者覆盖 MySQL 等套接字连接，后者覆盖 XXL-Job Admin 注册等 HTTP/HTTPS 请求；只设置前者仍可能导致 `ExecutorRegistryThread` 注册超时。Java 的这些参数使用通配符，不使用系统代理排除列表的 CIDR 写法。

上传页面：打开 `http://localhost:8080/`，使用已有在职员工的工号与密码登录后查看、上传和删除文档。页面使用同源 `satoken` Cookie 保持会话，刷新会恢复登录，退出或会话失效后回到登录表单。直接调用接口时也可携带 `satoken` 请求头；客户登录不能管理文档。

首页与真实静态资源允许匿名访问，业务接口仍保留鉴权；未登录/会话失效返回 HTTP 401，非员工访问文档返回 HTTP 403，响应沿用 `{code,msg,data}`。不会按 `.html` 等扩展名放行业务方法。隔离鉴权回归测试：`mvn -Dtest=SaTokenConfigTest test`，无需外部数据库或 Redis。

登录后点击“打开 AI 对话”，可在对话框中发送问题、接收流式回复、新建或切换历史会话、停止生成。前端以表单参数调用 `POST /chat/send`（`content`、可选 `conversationId`），解析具名 SSE：`conversation`、`token`（JSON 字符串，保留空格/换行）、`done`、`error`；通过 `/chat/list`、`/chat/messages` 恢复本人历史。消息保存到 MySQL，模型记忆按会话隔离；访问他人会话返回 404。当前仅通用模型对话，不执行知识库检索或完整 RAG 编排。

对话框左侧常驻“历史会话”列表，显示标题、更新时间和会话数量；点击记录加载消息并继续提问，“新对话”开启独立会话。“刷新历史”可获取异步生成后的最新标题；打开对话框和回答结束也会刷新列表。无记录和加载失败均有提示，历史消息读取失败时清空选中会话，避免向未加载的会话误发问题；窄屏列表显示在消息区上方。

选中历史会话后点击“删除选中会话”，确认后调用 `DELETE /chat/{conversationId}` 删除会话及其消息，成功后清空当前对话并刷新历史；取消不删除，失败显示错误并保留当前内容。未选中会话、加载消息或正在生成回复时禁用删除按钮。

新会话先以前 20 个字符作为临时标题，随后由 `title-summary-<conversationId>` 虚拟线程异步生成中文标题并写回数据库，不等待标题完成即可开始 SSE 回复；生成失败或返回空标题时保留临时标题，追问不重新生成。标题模型及 AI Service 为单例，无会话记忆，超时 30 秒、不重试。默认复用 DeepSeek 的地址、模型和密钥；可在本地配置覆盖 `title-summary.base-url`、`title-summary.model`、`title-summary.api-key`，接入千问兼容端点时将模型设为 `qwen3.5-flash` 并配置该端点的密钥（自动传 `enable_thinking=false`）。重新打开对话框或完成回答后重新加载的历史列表会读取最新标题。

模型 HTTP 客户端显式使用 JDK adapter（避免多个 SPI 实现冲突，并使用 JVM 默认 `ProxySelector`）；本机 DeepSeek 联调时原 Spring/Apache adapter 出现 TLS 握手中断，切换后已验证真实两轮回复与历史恢复。代理由运行环境设置，不在代码中硬编码地址，内网直连规则仍按上文配置。对话回归测试：`mvn -Dtest=ChatApplicationServiceTest,SaTokenConfigTest test`。

数据库初始文件：`src/main/resources/sql/tables.sql`、`retrieve_tables.sql`（MySQL `knowstack` 库）及 `src/main/resources/neo4j/test-data.cypher`。需要时手动执行；应用启动不自动导入。**不要在已有图数据库整份执行 `test-data.cypher`：其中包含 `MATCH (n) DETACH DELETE n` 和删除约束的语句。**

持久化模型按 `tables.sql` 的 12 张表建立：`document/entity|mapper`（文档、版本、片段、表元数据）、`chat/entity|mapper`（会话、消息）、`business/entity|mapper`（车辆、订单、员工、用户）及 `rag/entity|mapper`（问答缓存）。Mapper 继承 MyBatis-Plus `BaseMapper`，由应用入口统一扫描；`lock_version` 启用乐观锁，带 `deleted` 字段的表启用逻辑删除。SQL `JSON` 列在实体中保留原始 JSON 字符串，不自动解析为对象。

模型由 `ai/config/AiModelConfig` 注册为 LangChain4j 的 `EmbeddingModel`、`ChatModel` 和 `StreamingChatModel`。本机 API Key 放在已忽略的 `application-local.yml`，部署时使用 `DEEPSEEK_API_KEY`；切勿提交密钥。XXL-Job 原 2.3.0 容器保留为 `xxl-job-admin-pre242`，升级前数据库备份位于 T480s 的 `~/xxl_job-before-2.4.2.sql`。

AI Services 显式绑定 `AiModelConfig` 的 Bean：意图识别使用 `chatModel`，通用流式聊天使用 `streamingChatModel` 和基于 `DatabaseChatMemoryStore` 的 `chatMemoryProvider`（最近 10 条消息）。不要引用旧的 `openAiStreamingChatModel` 或 `langchain4j.open-ai.chat-model.*` 配置。Neo4j 仅使用 Spring Boot 的 Driver 与 LangChain4j 图检索依赖，不引入 Neo4j 向量库 starter；文档向量存储使用 Elasticsearch。

PDF/Word（`.pdf/.doc/.docx`）上传：`POST /api/documents/upload` 将原文件存 MinIO、文档/版本记录写 MySQL，事务提交后发布 `Uploaded` 事件。`document/event/DocumentEventListener` 的异步处理器接力：`Uploaded` → MinerU 解析为 Markdown（含图片描述与存储）→ `Converted` → `DocumentSplitService` 保存有序父子分段 → `Chunked` → `SegmentEmbeddingService` 写 Elasticsearch，状态到 `VECTOR_STORED`。Markdown（`.md`）/TXT（`.txt`）跳过 MinerU 直接进入同流水线：正文即源文件，`![...](http…)` 引用的远程图片在转换阶段被下载（单张 ≤10MB）、上传 MinIO `<docId>/<versionId>/images/` 并用视觉模型生成描述、把链接替换为 MinIO 地址；下载失败或非 URL 引用保留原样。切分方式可由前端 `splitType` 参数选择（SMART/TITLE/LENGTH/SEPARATOR/REGEX，TITLE 可带 `titleLevel`、SEPARATOR 带 `separator`、REGEX 带 `regex`），未传时 TXT 默认 LENGTH、其余默认 SMART（标题+父子分段）；`POST /api/documents/split/{id}` 手动重切同样接受这些参数。事件只携带文档 ID，原始文件从 MinIO 读取；每阶段按持久化状态幂等判定，同一文档使用 Redisson 锁 `document:processing:{id}`。`document/job/DocumentStageRecoveryJob` 由 XXL-Job 触发，扫描超时状态并补发事件（上传/转换/分段超过 1 分钟，转换中超过 15 分钟）；进程内事件不依赖消息队列，数据库状态负责重启补偿。手动切分遇占用返回 HTTP 409，切分事务提交后再发 `Chunked` 事件。
MinerU 客户端总等待上限为 10 分钟；文件状态为 `running` 且任务 `progress.completed/failed` 持续为 0 超过 5 分钟时提前报错（排队 `pending` 不计入）。这仅缩短卡住时的等待，不会重启服务端 worker；API `/v1/health` 正常也不代表队列正常消费。
图片视觉描述同样尽力而为:单次请求 3 分钟超时且不重试(`AiModelConfig` 中 `visionChatModel` 的 `maxRetries(0)`),超时/失败回退默认 alt"图片"。MinerU 与 Ollama 视觉模型共用 Yoga 的 GPU,同时解析大 PDF 会让 qwen3-vl 显著变慢,属预期现象而非故障。


XXL-Job Admin 已创建并启用自动注册执行器 `know-engine` 下的 BEAN 任务 `documentStageRecovery`，Cron `0 * * * * ?`（每分钟一次），阻塞策略“单机串行”。`config/XxlJobConfig` 注册执行器（默认端口 `9999`）；Admin 必须能回连该端口。多网卡/代理环境用 `XXL_JOB_EXECUTOR_IP` 指定 Admin 可达的 IP，避免自动注册到代理地址。执行器日志默认写入 `${user.home}/.knowstack/xxl-job`（可用 `XXL_JOB_LOG_PATH` 覆盖），避免 XXL-Job 在非 Linux 环境写默认 `/data/applogs` 失败。Admin 未配置/任务未启动时**不会**自动补发。通过 Admin 的“执行一次”和调度日志核验任务运行，阶段处理结果仍以应用日志及文档状态为准。

XXL-Job 只扫描状态并补发事件，不在扫描器内执行转换、切分或向量化。补发事件与实时 listener 撞车时，处理阶段共用 `document:processing:{id}` 的 Redisson 非阻塞锁：拿不到锁就跳过本次重复事件，下次定时扫描仍可补偿未完成的持久化状态；拿到锁后重新读取文档状态再决定是否执行。切分事务在持锁期间提交，不靠对扫描器或用户单独加锁。

历史文档：`GET /api/documents?page=1&size=20` 按创建时间倒序分页（`size` 最大 100，包含总数）；上传页面可查看、翻页和删除。`DELETE /api/documents/{id}` 在文档处理锁内物理删除全部版本/分段、表元数据、该文档的 `custom_data_query_<id>` 表、MinIO 原文件及 `<id>/` 下转换文件/图片，并按分段 ID 清理 ES 向量；处理中的文档返回 409。跨 MySQL、MinIO、ES 不存在统一事务：外部资源清理失败时保留文档记录以便重试，已清理的资源不会自动恢复。

切分时父子段和无内置 ID 的普通切分段统一生成雪花 `chunkId`；子段 `metadata.parentChunkId` 指向已保存的父段 ID，向量 ID 使用子段 `chunkId`。多实例部署必须为每个实例设置不同的 `SNOWFLAKE_WORKER_ID`（0–1023，重启后也不能与同时运行的实例重复）；未设置时按 PID 低 10 位回退，仅适合单实例开发。`sql/tables.sql` 对新建库设 `chunk_id NOT NULL UNIQUE`；已建库不会自动改表，先检查历史空值/重复值及 ES 向量引用，必要时重切旧文档，再手动加唯一索引，不能直接对旧段改 ID 而不更新向量引用。

表格入库：统一使用 `POST /api/documents/upload`；后端识别 PDF/Word/Markdown/TXT 走文档解析流水线，Excel `.xls/.xlsx/.xlsm/.xlt/.xltx/.xltm` 与 UTF-8 `.csv` 走 MySQL 导入。CSV 按 RFC 4180 解析引号、逗号、跨行字段和 UTF-8 BOM；原文件存 MinIO，Excel 首张工作表或 CSV 的首行作为表头，其余行写入 `custom_data_query_<docId>`，列元数据写入 `table_meta`；成功状态为 `STORED`。`.xlsb` 二进制工作簿尚未支持。尚无 Text2SQL 查询接口。MySQL 建表隐式提交，失败时清理新表，但可能保留 `INIT` 文档记录。

新导入表的字段名固定为 `col_1`、`col_2`…（**不再用表头作为字段名**）；原始表头保留在 `table_meta.columns_info` 中供查询时映射。**已创建的表不会自动改名**：例如早期以表头命名的列仍保留，需核对其原始表头与现有查询依赖后再手动迁移或重新上传。
