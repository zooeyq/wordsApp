# 词笺 wordsApp

本地开发使用 Java 21、Spring Boot 3.5、H2，以及 Vue 3、TypeScript 和 Vite。项目根目录是 Maven 后端，frontend 是独立的 npm 工程。

## 界面

首页：左边是词表与示例词，右边是打印出来的 A4 默写纸预览。打印时可以同时勾选多个词表和多种内容；空词表会被自动跳过，不会印出只有标题的白纸。

![首页](docs/home.png)

词表页：每个词带音标、中文释义和词形变化（过去式 / 过去分词 / 现在分词 / 三单 / 复数）。词表超过 100 个词时，底部出现「上一页 / 第 N / M 页 / 下一页」，每页 100 个；打印时仍然整本一次取全。

![词表](docs/list.png)

手机宽度（打印走 A4，手机上主要用拍照导入和核对）。

<img src="docs/mobile.png" width="330" alt="手机宽度下的首页">


## Windows 试用

安装 JDK 21、Maven 和 Node.js 22.12+ 或 24。双击 start-wordsApp.cmd，打开 http://127.0.0.1:8787 。脚本在缺少 `target\words-app-0.3.0.jar` 时会先运行 `mvn package`；前端界面使用仓库里已构建的 `src/main/resources/static`，打包时放进 jar 并由后端直接提供，启动阶段只运行 `java.exe`，不再拉起 Vite 开发服务器。应用日志写入 `data\words-app.log`，启动失败时脚本会打印最近日志。关闭标题为「wordsApp - 8787」的窗口即可停止应用。第一个注册并验证的用户可管理邀请。本地邮件记录在 data/mailbox.txt。示例词表允许访客预览与打印。

## 分别开发

在根目录运行 `mvn spring-boot:run`，后端会在 http://127.0.0.1:8787 提供接口与已构建的界面。需要前端热更新时，在 frontend 目录运行 `npm ci` 和 `npm run dev`，网页通过相对路径 /api 访问服务；Vite 将该路径转给 127.0.0.1:8787，登录会话在这个入口下使用。修改 frontend/src 后执行 `npm.cmd --prefix frontend run build`，构建产物会直接写入 `src/main/resources/static`，`start-wordsApp.cmd` 与 `mvn package` 使用的就是这份产物。

登录状态存在服务端会话里，浏览器侧是带 `Max-Age=30d` 的 `JSESSIONID`，所以关掉浏览器再打开仍然是登录状态；换域名（`127.0.0.1` 与 `localhost`）或重启后端会失效。查词页一次最多显示 300 条命中，超出时提示「只显示前 300 条」并给出命中总数；需要看全量就再输入几个字母缩小范围。

## 拍照识别

照片通过 Windows 自带的 OCR 引擎识别（scripts/ocr.ps1，其他平台回落到 tesseract）。系统必须装有**英文**识别语言包，否则会退回中文模型，把 of 认成「斷」、look 认成「℃ ok」。管理员 PowerShell 执行一次即可：

```
Add-WindowsCapability -Online -Name "Language.OCR~~~en-US~0.0.1.0"
```

装完重启后端；导入面板里读一次 `/api/ocr/languages`，没装英文包时会直接给出这条命令。

## 词库

`data/words.mv.db` 的 `lexicon` 表决定导入核对与查词时能自动补全哪些词。仓库里只带了 `src/main/resources/sample.tsv` 的 16 个示例词；完整的英汉词库来自 [ECDICT](https://github.com/skywind3000/ECDICT)（76 万词条，MIT License，Copyright (c) 2025 Linwei），已导入 769,684 个词，其中 250,824 个带音标、96,273 个带词形变化。ECDICT 本身只有 28% 的词带音标，缺的那部分由 [CMUdict](https://github.com/cmusphinx/cmudict)（发音词典，BSD-2 License，Copyright (C) 1993-2015 Carnegie Mellon University）补了 33,063 个单词——把 ARPAbet 转成 IPA 后只填空缺，短语与缩写不动。

重新生成并导入词库（首次需要下载 `data/ecdict.csv` 约 66 MB，`data/cmudict.dict` 约 3.6 MB）：

```
curl -L -o data/ecdict.csv https://github.com/skywind3000/ECDICT/raw/master/ecdict.csv
curl -L -o data/cmudict.dict https://github.com/cmusphinx/cmudict/raw/master/cmudict.dict
node scripts/build-ecdict.mjs --csv data/ecdict.csv --out data/lexicon.tsv --sql data/lexicon.sql --cmu data/cmudict.dict
scripts\import-lexicon.cmd        :: 导入前先停掉后端，H2 同一时刻只允许一个进程
```

不加 `--cmu` 也能跑，只是音标会少 3.3 万个。`cmudict.dict` 是 ARPAbet（`dictionary  D IH1 K SH AH0 N EH2 R IY0`），脚本里的 `arpaToIpa()` 负责转 IPA 并把重音记号放到音节首（`/ˈdɪkʃəˌneri/`）。ECDICT 自带的音标是 ASCII 近似写法（西里尔 `ә`、撇号当重音、冒号当长音符号），`normIpa()` 会统一成标准 IPA（`/əˈbændən/`、`/kəmˈpjuːtə/`），这样两批音标在同一个列表里不会混着两种风格。

`build-ecdict.mjs` 会把释义压成每词一行（多行释义取前 3 行、把 `,;，；` 统一成 `；`），按小写去重（同形多条时优先牛津核心词、柯林斯星级、考试标签与词频），并跳过 `sample.tsv` 里已经内置的 16 个词，避免与启动时种入的示例词撞主键。加 `--tag cet4` 可以只导入四级词汇。

`import-lexicon.cmd` 调用 H2 自带的 RunScript：`java -cp <h2.jar> org.h2.tools.RunScript -url "jdbc:h2:file:./data/words" -script data/lexicon.sql`。注意**不要加 `-user`/`-password`**——应用没有配置数据库用户名，加了会报 28000 认证失败。

`lexicon.exchange` 存 ECDICT 原样的词形变化串，形如 `i:going/p:went/d:gone/3:goes`（p 过去式、d 过去分词、i 现在分词、3 三单、s 复数、r 比较级、t 最高级），由前端 `formsOf()` 转成「过去式 went · 过去分词 gone」显示。老库升级时 `schema.sql` 里的 `alter table ... add column if not exists exchange` 会自动补列。

### 释义校订

ECDICT 个别词条本身缺义项，例如 `loophole` 只收了「枪眼、小窗、换气孔」，没有「漏洞」；`clone` 只有「无性系」，没有「克隆」。这类缺口不是导入脚本截断造成的（`tidy()` 的 3 行上限只影响不到 1% 的词），换词库也补不齐，所以用一张人工校订表兜底：`src/main/resources/corrections.tsv`，每行 `单词<TAB>完整释义`，`#` 开头是注释。

后端启动时会把表里的词写进 `lexicon`（`source='校订'`），并同步刷新 `entries` 里来自 ECDICT 的旧释义；用户在界面里手动改过的词条（`source='手动录入'`）不会被覆盖，`lexicon` 原有的音标和词形变化也会保留。目前收录 loophole、clone、cyberspace、learned、bait、bitch 六个词；遇到新的缺义项，加一行后重新打包并重启即可。

## 代码导航

前端代码位于 `frontend/src`。

| 功能 | 文件 |
| --- | --- |
| 页面切换、账户状态、弹窗和保存后的刷新 | `App.vue` |
| 首页、词表详情、查词、共用的单词行 | `CollectionView.vue`、`ListView.vue`、`SearchView.vue`、`EntryTable.vue` |
| 词表加载、分页和末页计算 | `useWordList.ts` |
| 账户表单、导入核对、照片文本解析 | `AccountPanel.vue`、`ImportPanel.vue`、`wordParser.ts` |
| 打印选择、预览和打印内容 | `PrintPanel.vue`、`printPlan.ts`。每张非空词表按选中的模式生成内容，实际页数由浏览器决定 |

后端代码位于 `src/main/java/app/words`。

- `Accounts` 接收账户请求，`AccountService` 处理注册、激活、重置、邀请和管理操作。`AccountSession` 校验登录状态与管理员身份，`PasswordHasher` 管理密码派生和比对，`AttemptLimiter` 限制请求频率，`MailService` 负责邮件投递。
- `Notebook` 接收词表、查词和图片识别请求。`WordListService` 负责归属检查、分页、搜索和导入事务。
- `LexiconService` 按输入顺序返回查询结果。`LexiconInitializer` 在启动时加载示例和校订释义。
- `OcrService` 调用识别引擎，Windows 脚本位于 `scripts/ocr.ps1`。`ProjectPaths` 负责定位项目资源。

## 测试

在项目根目录运行 `mvn test`。测试使用内存 H2，账户流程通过测试邮箱接收验证码，不读写正式词库或发送真实邮件。

在 `frontend` 目录使用 Node.js 24 运行 `npm test`，检查可选拼写、短语、照片杂行和打印分组。运行 `npm run build` 执行 TypeScript 类型检查和生产构建。

## 构建与部署

根目录执行 `mvn package` 生成包含静态界面的后端 JAR；frontend 执行 `npm run build` 做类型检查并把产物写入 `src/main/resources/static`。部署时可以直接运行该 JAR，也可以仍由静态服务器提供同一份静态界面并将同域 /api/ 原样反向代理给 Spring Boot。后端工作目录应包含 scripts 和持久化的 data 目录。多人使用前配置 HTTPS 和 SMTP，先在受控环境创建站主。内置示例词库用于体验，完整的 ECDICT 词库按上面的步骤导入。

代码以 MIT License 发布（`LICENSE`）。词库数据的许可见上文「词库」一节。

H2 同一时刻只允许一个进程写库，所以用 DBeaver/H2 Console 连库前要先停掉后端。临时想边跑边看库，可以 `set WORDS_AUTO_SERVER=TRUE` 再启动，连接串用 `jdbc:h2:file:./data/words;AUTO_SERVER=TRUE`（用户名留空）。`data/` 里的中间文件（`ecdict.excel.csv`、`lexicon.excel.csv`、`lexicon.sql` 约 170 MB）随时可以删，运行 `scripts\clean-data.cmd` 清理，加 `clean-data.cmd backups` 连 `words.before-*.mv.db` 一起删。
