# wordsApp 调试指南

适用版本 0.2.0。先启动 Spring Boot，选择「开发环境」或「本地 Spring Boot 服务」。默认地址为 `http://127.0.0.1:8787`，接口路径已含 `/api`。测试和正式环境尚未配置。请使用独立测试账号，尤其是改密、停用和删除操作。

## 第一次登录

1. 调用 `GET /api/setup`。若 first 为 true，使用注册接口「首个账号」示例，首个用户会成为站主。否则由站主调用 `POST /api/admin/invite` 生成邀请码，使用「受邀注册」示例。邀请码 48 小时内一次有效。
2. 用自己的测试邮箱和密码调用 `POST /api/register`。若 localMail 为 true，从运行后端的机器上查看 `data/mailbox.txt`，否则查收邮件。把激活码填入 `POST /api/verify` 的 code。首次激活码有效期 24 小时。
3. 调用 `POST /api/login`。成功响应为 200 空正文。保留 Set-Cookie 下发的 JSESSIONID，后续请求使用同一主机。不要在 localhost 和 127.0.0.1 间切换。
4. 调用 `GET /api/me`。若返回 401，先检查请求是否只带了一个有效的 JSESSIONID。若鉴权栏仍引用 `{{apiKey}}`，使用本机私有值填写会话 ID，或关闭重复的手动鉴权并让 Cookie 管理器发送。不要把真实会话保存到共享示例。
5. 找回密码先调 `POST /api/recover`。已激活账号收到重置码，未激活账号收到激活码，有效期均为 1 小时。重置用 `POST /api/reset`，登录后改密用 `POST /api/password`。改密后重新登录。

## 照片或文本导入

| 步骤 | 请求与检查 |
| --- | --- |
| 识别照片 | 可先查 `GET /api/ocr/languages`。用 `POST /api/ocr` 上传单张图片，表单字段 image 选 File。文件不超过 12 MB。直接输入英文可跳过。 |
| 整理文本 | 取响应的 text，去掉编号与杂行，保留短语。将 harbo(u)r 展开成 harbor 和 harbour。前端负责这一步。 |
| 查询词典 | `POST /api/lookup` 直接发送字符串数组，如 `["adapt","zzexampleword"]`。检查顺序、音标和释义，未命中的单词可手填。 |
| 保存 | `POST /api/import` 中的 items 接收上一步返回的对象数组。手动校订请把 source 设为「手动录入」。新建使用 name，追加使用 listId。 |
| 核对 | 记录返回的 id 作为 listId。首次使用新表导入上面的两项应得到 added=2、pending=1。原样追加会得到 duplicates=2。 |

每批最多 1000 条，前端保存每批 500 条。各批独立提交，中途失败先核对已保存的词表。pending 是 added 的子集，提交总数等于 added + duplicates + skipped。

## 词表导出与导入（跨账号迁移）

| 步骤 | 请求与检查 |
| --- | --- |
| 导出 | 登录后调用 `GET /api/lists/export`。不传 `ids` 导出全部，传 `ids=1,2` 导出指定词表（最多 100 个，传空值或非正整数返回 400）。响应是附件下载，检查 `Content-Disposition`、`Cache-Control: no-store`、`X-Content-Type-Options: nosniff`；保存响应正文为 `.json` 文件。响应只含词表名和词条内容，不含账号身份或内部 ID。 |
| 预览 | 把导出文件原样作为 `POST /api/lists/import/preview` 的 JSON 请求体（不超过 5 MB，UTF-8，兼容 BOM）。检查 `lists[].entries/valid/failed/simple`、`exists`（是否同名）、`existingCount`、`sameNameDuplicate`、`fileDuplicate`、`suggestedNewName` 和 `samples`（前 5 个有效单词及中文释义，不足 5 个全部返回）；预计重复数合并 = `sameNameDuplicate + fileDuplicate`、另存 = `fileDuplicate`，与实际导入结果一致；预览不写库。 |
| 导入 | `POST /api/lists/import`，请求体为 `{"file": 导出文件内容, "targets": [{"index":0,"mode":"merge"}]}`。mode 选 `merge`（合并到同名词表，不存在则新建）或 `new`（另存为新词表，可带 `name`，不传则自动生成唯一名）；也可省略 targets，同名默认合并、不同名默认新建。外层包装最大 6 MB，内嵌 file 仍不超过 5 MB。 |
| 核对 | 记录返回的 `lists[].listId` 和 `totals.added/duplicates/failed`。重复单词默认跳过且不覆盖已有释义与 simple 标记；再导一次同文件应全部计入 duplicates。失败或校验错误整单回滚，不改变原有词表；用户传别人的词表 ID 导出返回 404。 |

限制：单文件最多 100 个词表、单表 5000 条、总计 20000 条；词表名 1～100 字。文件为空、非 JSON、format/version 不符、非法 `ids`、超过 5 MB 或错误 Content-Type 分别返回 400 / 413 / 415 及中文 `message`。OpenAPI 文档里的导出/预览/导入示例由 `OpenApiExamplesTest` 实际调用校验。

## 词表、查词和编辑

- `GET /api/lists` 返回个人词表。将目标 ID 填入调试用例的 `{{listId}}`，也可直接替换路径参数。不要照抄示例数字。
- `GET /api/lists/{id}?page=1&size=100` 获取词条。items[].ID 填入 `{{entryId}}`，items[].LID 是词表 ID。页码越界时服务端返回实际页码。
- `GET /api/search?q=ada` 在自己的词表中搜索英文子串。total 是全部命中数，shown 最多为 300。返回的 NAME 表示来源词表。
- `PUT /api/lists/{id}/entries/{entry}` 会覆盖词条。保留原值时也要提交 ipa、meaning 和 exchange。成功后再查详情确认。
- 重命名使用 `POST /api/lists/{id}/rename`。移除单词使用 `DELETE /api/lists/{id}/entries/{entry}`。删除整表会同时删除全部词条，只对测试词表执行。
- 站主通过 `GET /api/admin` 查询用户，目标用户 ID 填入 `{{userId}}`。停用与恢复会让该账号的旧会话失效。非站主访问管理接口返回 403。

## 打印与验收

打印由浏览器完成，没有单独的 PDF 接口。每个选中的词表请求 `GET /api/lists/{id}?size=0`，空表跳过。访客从 `GET /api/sample` 获取示例。

| 模式 | 页面内容 |
| --- | --- |
| 中译英 | 三栏，显示中文释义，留空填写英文 |
| 英译中 | 三栏，显示英文，留空填写中文 |
| 单词 + 释义 | 两栏，每个英文单词后紧跟中文释义，缺失时显示「〔待补全〕」 |
| 完整词表 | 两栏，显示单词、音标、释义及词形 |

在浏览器预览选择 A4 纵向，检查长释义、分页和空词表。页面上的遮挡状态不影响打印。实际页数由浏览器决定。

## 常见问题

业务校验错误通常返回 message。缺少请求参数、请求体无法解析或上传超限时，可能收到 Spring 默认错误结构。401 先重新登录，403 检查站主身份，404 核对词表归属。注册、找回、改密和登录共用同一 IP 的限流窗口，10 分钟内最多 35 次，收到 429 后等待再试。
