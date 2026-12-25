# 评论与附件

启动后可打开 [管理页](http://127.0.0.1:8080/admin/index.html)。浏览器使用配置管理员的 HTTP Basic 凭据。调用 `/api/admin/**` 也可使用具有 `ADMIN` 角色的 [账号会话](accounts.md)。管理页面只连接本站 API。

[查看图片、音频和视频的审核界面](admin-preview.png)

## 给一条评论添加附件

下面的 PowerShell 7 示例使用原生 API。用实际文件路径替换 `./photo.png`。对于博客里的页面路径，保留与组件完全相同的斜杠。

```powershell
$base = 'http://127.0.0.1:8080'
$key = [uri]::EscapeDataString('/nightcord-demo')
$inputBody = @{ nickname = '小叶'; content = '这是我拍的照片。' } | ConvertTo-Json
$draft = Invoke-RestMethod -Method Post -Uri "$base/api/sites/Twilight/comments?articleId=$key" -ContentType 'application/json; charset=utf-8' -Body $inputBody
$headers = @{ 'X-Upload-Token' = $draft.uploadToken }
Invoke-RestMethod -Method Post -Uri "$base/api/comments/$($draft.id)/attachments" -Headers $headers -Form @{file = Get-Item -LiteralPath './photo.png'}
```

1. 创建响应返回评论 UUID 和 `uploadToken`。令牌只在创建时返回，有效期为 30 分钟，数据库保存摘要。请勿把它放在 URL 或日志中。
2. 对每个附件单独发送一次 multipart 请求，字段名为 `file`。评论和每个附件分别提交。上传失败时已创建的评论仍在待审列表中，可凭原令牌重试失败的文件。首次修改审核状态会撤销访客上传权限，恢复待审也不会重新发放令牌。
3. 管理员可直接使用认证上传，无需访客令牌。第三方组件提交的评论和导入的旧评论也可以由管理员补充附件。
4. 审核通过后，原生列表中的 `attachments` 含文件名、大小、媒体类型和相对 URL。Artalk 用 Markdown 显示图片及音视频链接，Waline、Twikoo 接收含媒体元素的 HTML。客户端可能按自身渲染规则调整展示。

## 审核和可见性

| HTTP 接口 | 行为 |
| --- | --- |
| `GET /api/admin/comments` | 默认待审核。可按 `siteKey`、`articleId`、`status` 过滤，`page` 从 1 开始，`limit` 默认 20，最大 100 |
| `PATCH /api/admin/comments/{id}/approve?expectedVersion=1` | 审核通过。可选的版本号取自列表中的 `version`，评论或附件变化时拒绝过期审核。管理页自动传入版本号 |
| `PATCH /api/admin/comments/{id}/reject` | 拒绝 |
| `PATCH /api/admin/comments/{id}/spam` | 标记为垃圾评论 |
| `PATCH /api/admin/comments/{id}/pin`、`unpin` | 置顶或取消置顶，仅允许置顶已通过的主评论 |
| `DELETE /api/admin/comments/{id}` | 软删除评论，保留回复及文件 |
| `PATCH /api/admin/comments/{id}/restore` | 将已删除、已拒绝或垃圾评论恢复为待审，需重新审核 |
| `GET /api/admin/attachments/{id}` | 管理员预览，包括未公开的文件 |
| `DELETE /api/admin/attachments/{id}` | 永久删除附件记录，事务提交后清理对应文件或对象。启用 S3 版本控制时，历史版本可能保留 |
| `GET /api/attachments/{id}` | 公开读取可见评论的附件，支持 HEAD、Range。隐藏的文件对访客返回 404 |

状态筛选支持 `PENDING`、`APPROVED`、`REJECTED`、`SPAM`、`DELETED` 和 `ALL`。只有评论和全部祖先均已通过时，公众才可查看该评论和附件。隐藏一条评论不会修改下级回复各自的状态。恢复父评论并再次通过审核后，原本已批准的后代才重新出现。已删除的评论必须先恢复。

## 附件存储配置

每次启动只使用一种存储策略。原始文件名、媒体类型和大小保存在数据库中。已有实例切换存储类型、目录、桶或前缀前，先[迁移旧附件](development/storage.md#远程存储与迁移)。修改配置不会搬迁文件。

| 环境变量 | 默认值 | 说明 |
| --- | --- | --- |
| `NIGHTCORD_STORAGE_TYPE` | `local` | 本地文件用 `local`，对象存储用 `s3` |
| `NIGHTCORD_STORAGE_ROOT` | `./nightcord-files` | 仅本地存储使用。相对路径以应用工作目录为基准，Docker 镜像默认使用 `/data/files` |
| `NIGHTCORD_S3_BUCKET` | 空 | 选用 S3 时必填。提前创建私有桶，填写桶名 |
| `NIGHTCORD_S3_REGION` | `us-east-1` | 填写桶所在区域或兼容服务要求的签名区域 |
| `NIGHTCORD_S3_ENDPOINT` | 空 | Amazon S3 默认留空。兼容服务填写容器或应用可访问的服务地址，不含桶名 |
| `NIGHTCORD_S3_PREFIX` | `attachments` | 默认对象键为 `attachments/<UUID>`。前缀为空时直接使用 UUID |
| `NIGHTCORD_S3_PATH_STYLE` | `false` | 兼容服务要求以路径访问桶时设为 `true` |
| `NIGHTCORD_MAX_BYTES` | `20971520` | 每个文件最大 20 MiB，按字节设置 |
| `NIGHTCORD_REQUEST_LIMIT` | `21MB` | 整个 multipart 请求的上限，需预留表单开销 |
| `NIGHTCORD_MAX_PER_COMMENT` | `5` | 单条评论附件上限 |
| `NIGHTCORD_PUBLIC_URL` | 空 | 生成第三方组件附件链接的地址，留空使用本次请求的服务地址。反向代理部署建议设置为公开的 HTTPS 地址 |

本地文件以 UUID 命名，存储目录应放在静态网站目录之外。使用 S3 时，前端仍访问 Nightcord 的附件接口，`NIGHTCORD_PUBLIC_URL` 填后端地址。凭证、访问权限和示例见 [S3 部署说明](docker.md#使用-s3-存储附件)。

备份时同时保存数据库和对应的文件目录或桶中对象。上传回滚会触发新附件清理。永久删除提交后若清理失败，应用会记录错误，可能留下孤立文件或对象。

## 可上传的附件格式

[`AttachmentService`](../src/main/java/io/github/aaaasssddf/nightcord/service/AttachmentService.java) 在写入存储前读取最多 64 KiB，交给 [`AttachmentMedia.detect`](../src/main/java/io/github/aaaasssddf/nightcord/service/AttachmentMedia.java) 检查文件内容和容器头。扩展名和客户端声明的 MIME 类型不能决定是否放行。无法识别或不在允许范围内的格式返回 HTTP 415。

| 类别 | 可识别的格式 | 限制 |
| --- | --- | --- |
| 图片 | JPEG、PNG、GIF、WebP | 前三种检查图像尺寸，WebP 检查文件长度和 VP8 系列标记 |
| 音频 | MPEG 音频（如 MP3）、WAV、Ogg、部分 MP4 音频 | Ogg 识别 Opus 或 Vorbis。MP4 容器优先按视频品牌匹配，其余仅接受检测为 `audio/mp4` 的文件 |
| 视频 | 部分 MP4、WebM | MP4 检查 `ftyp` 和品牌白名单，WebM 需检测到 VP8、VP9 或 AV1 视频轨标记 |

本地存储和 S3 均接收表中的全部类别。自定义[存储策略可声明支持的类别](development/storage.md#声明支持的附件类别)，例如只接收图片。被当前策略拒绝的上传同样返回 HTTP 415，不会转存到其他位置。收窄类别不影响已有附件的下载与删除。

文件头检查不能保证文件可完整解码，也不进行转码或病毒扫描。对公网开放上传前建议配置请求频率限制和存储配额。
