# 历史评论导入

将数据导出为 JSON，使用管理员账号请求 `POST /api/admin/imports/comments`。接口只处理请求里的评论数据，不读取服务器路径、不抓取旧站链接，也不会下载或搬运附件。先备份目标库并试运行，再正式写入。

## 先试运行

将下面的内容以 UTF-8 保存为 `comments.json`，或直接在管理页选择 [示例文件](comments.example.json)。样例把回复放在主评论之前，服务会按引用关系排序。管理页预检时强制试运行，点击“确认导入”才正式写入，即使文件中原先写了 `dryRun: true`。

```json
{
  "siteKey": "Twilight",
  "format": "NIGHTCORD",
  "source": "blog-2025",
  "dryRun": true,
  "comments": [
    {
      "externalId": "42",
      "articleId": "post-17",
      "parentExternalId": "41",
      "nickname": "小叶",
      "content": "我也遇到了这个问题。",
      "createdAt": "2025-11-02T10:00:00+08:00"
    },
    {
      "externalId": "41",
      "articleId": "post-17",
      "nickname": "小林",
      "content": "切换数据库后如何保留评论？",
      "createdAt": "2025-11-01T09:30:00+08:00",
      "status": "APPROVED"
    }
  ]
}
```

在 PowerShell 中运行下列命令。curl 会提示输入管理员密码，远程部署时使用 HTTPS。

```powershell
curl.exe -u admin -H "Content-Type: application/json" --data-binary "@comments.json" "http://127.0.0.1:8080/api/admin/imports/comments"
```

空库试运行的预期结果如下。站点、文章、评论和映射表均无新增记录。

```json
{"dryRun":true,"total":2,"imported":0,"wouldImport":2,"skipped":0,"ids":{}}
```

将 `dryRun` 改为 `false`，再次运行同一命令即可写入。省略该选项也会正式写入。正式响应的 `ids` 将来源 ID 映射到 Nightcord UUID，包含本次新增和已跳过的记录。示例中的主评论可公开查看，回复仍需审核。

## 请求约定

- `siteKey` 指定唯一的目标站点，最多 100 字符。不同来源站点请拆成多批请求。新站点和文章在正式写入时自动创建。
- `format` 默认 `NIGHTCORD`。从旧平台导出的文件中提取评论记录数组，放在 `comments` 中。每批使用一种格式。若原文件每行一个 JSON 对象，先将这些对象组成数组。
- `source` 是旧数据集的固定标识，最多 64 字符，默认取格式名小写。分批导入和失败重试时必须保持相同。来自不同旧库的同名站点宜指定不同的 `source`。
- `comments` 每批 1 至 500 条，含嵌套回复。整个请求上限 4 MiB。嵌套数组最多 32 层，更深的对话请使用扁平记录。单条评论的祖先链含自身最多 1000 条。
- 文章标识最长 200 字符。把旧路径改为博客正在使用的固定文章标识后再导入。路径中的域名和末尾斜杠会原样保留。
- 评论来源 ID 长度上限 200 字符，可使用字符串或整数。`0`、空串、空值和省略均表示无父评论，不能用作记录自身的 ID。昵称和正文必填，分别最多 100 和 10000 字符。可选邮箱必须有效，最长 254 字符，网址最长 2048 字符。
- 时间可传整数毫秒、10 位秒数、ISO 8601 时间或 `2025-11-01 09:30:00 +0800`。无时区的日期时间按 UTC 处理。缺少创建时间时使用更新时间，均缺失时使用导入时间。

## 来源格式

| 字段 | NIGHTCORD | ARTALK | WALINE | TWIKOO |
| --- | --- | --- | --- | --- |
| 来源评论 ID | `externalId` 或 `id` | `id` | `objectId` 或 `id` | `_id` 或 `id`，支持 `$oid` |
| 文章标识 | `articleId` | `page_key` | `url` | `url` |
| 直接父评论 | `parentExternalId` 或 `parentId` | `rid` | `pid` | `pid` |
| 根评论 | `rootExternalId` 或 `rootId` | 根据父评论推导 | `rid` | `rid` |
| 昵称、邮箱、网址 | `nickname`、`email`、`website` | `nick`、`email`、`link` | `nick`、`mail`、`link` | `nick`、`mail`、`link` |
| 正文 | `content` | `content` | `orig` 或 `comment` | `orig` 或 `comment` |
| 时间 | `createdAt`、`updatedAt` | `created_at` 或 `date`、`updated_at` | `insertedAt` 或 `time`、`updatedAt` | `created`、`updated` |

[Artalk 的 Artrans](https://github.com/ArtalkJS/Artalk/blob/master/docs/docs/en/guide/transfer.md) 可将单站点记录数组直接放到 `comments`，设置 `format` 为 `ARTALK`。Waline 的 `children` 和 Twikoo 的 `replies` 可嵌套提交，回复未注明文章时继承外层文章。HTML 格式的 `comment` 会提取为纯文本，若提供 `orig` 则优先使用它。密码、登录身份、IP、徽标、赞数、置顶与附件不迁移。历史评论不会签发访客上传令牌。

## 审核与重试

- 默认待审核。可明确指定 `status` 为 `PENDING`、`APPROVED`、`REJECTED`、`SPAM` 或 `DELETED`，大小写均可。`waiting` 归入待审核。未给出状态时，Artalk 的 `is_pending=false` 或 Twikoo 的 `isSpam=false` 表示已通过。明确的删除、垃圾或隐藏标记优先，隐藏的祖先会阻止整条回复链公开。
- `siteKey + source + externalId` 共同识别一条历史评论。同一批内重复 ID 会报错。分批时先写入父评论，下一批可直接用相同来源的旧 ID 引用它。
- 重新提交相同内容会跳过已有记录，不会覆盖导入后的人工审核结果。若同一来源 ID 对应不同的规范化记录，接口返回 HTTP 409。请核对源数据，不要靠更换 `source` 重复导入。
- 缺失父评论、循环引用、跨文章回复、错误根评论、无效时间或格式错误返回 HTTP 400。请求超过 4 MiB 返回 HTTP 413。每批独立提交，校验或写入失败时整批不生效，已成功的早期批次保留。
