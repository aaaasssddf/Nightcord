# 使用 Docker 部署 Nightcord

从项目根目录执行命令。Dockerfile 使用 Maven 和 JDK 21 构建，运行阶段只复制应用 JAR，使用 Java 21 和普通用户 `nightcord`。构建上下文只包含 `pom.xml` 和 `src/main`，无需提供登录凭证。

## 使用 Compose 启动

```powershell
docker compose up -d --build --wait
docker compose ps
docker compose logs nightcord
```

默认使用 SQLite 和游客评论。[健康检查](http://127.0.0.1:8080/actuator/health)应返回 `{"status":"UP"}`。[管理页](http://127.0.0.1:8080/admin/index.html)默认用户名为 `admin`，本次启动的随机密码见日志。要固定密码，请在根目录 `.env` 中设置 `SPRING_SECURITY_USER_PASSWORD`。

若 8080 已被占用，在 `.env` 中写入 `NIGHTCORD_PORT=18080`，同步调整博客的服务地址及平台回调。默认只监听宿主机回环地址，适合本地和同机反向代理。需要绑定其他地址时可设置 `NIGHTCORD_BIND`。对外提供服务请使用 HTTPS。

## 配置社交登录

首次配置可将 [`.env.example`](../.env.example) 复制为根目录的 `.env`，已存在时直接编辑。以下为本地 Hexo 使用 GitHub 登录的例子，请将两处占位值换成实际凭证。

```dotenv
SPRING_PROFILES_ACTIVE=sqlite,github
NIGHTCORD_ALLOWED_ORIGINS=http://127.0.0.1:4000
GITHUB_CLIENT_ID=替换为客户端ID
GITHUB_CLIENT_SECRET=替换为客户端密钥
```

在 GitHub OAuth App 登记 `http://127.0.0.1:8080/login/oauth2/code/github`。白名单填**博客来源**，回调填**后端地址**。浏览器若打开 `http://localhost:4000`，白名单也要使用该来源。多个来源以逗号分隔，只填写受信任的来源。

每次选择一个数据库配置，再追加需要的登录渠道，例如 `sqlite,github,qq`。各平台的变量和回调路径见[外部登录配置](accounts.md#启用外部登录)。公网部署时，将 `NIGHTCORD_LOGIN_BASE` 和 `NIGHTCORD_PUBLIC_URL` 设为后端对外地址，例如 `https://comments.example.org`，末尾不加斜杠。QQ 互联需登记符合平台要求的公网回调。

修改 `.env` 后执行以下命令，Compose 会应用新的环境变量，无需重新构建镜像。终端已设置的同名变量优先于 `.env`。

```powershell
docker compose up -d --wait
Invoke-RestMethod http://127.0.0.1:8080/api/auth/providers
```

返回的列表只包含已启用的外部渠道，游客模式下为空。仅执行 [`docker compose restart`](https://docs.docker.com/reference/cli/docker/compose/restart/) 不会重新读取配置。

## 使用 S3 存储附件

默认使用本地存储。切换前先创建私有桶。已有实例请先[停写并迁移附件](development/storage.md#远程存储与迁移)，应用不会自动复制或回退到本地。为每个实例使用独立的桶或前缀。

在根目录 `.env` 中加入以下配置，将示例桶名和区域替换为实际值。

```dotenv
NIGHTCORD_STORAGE_TYPE=s3
NIGHTCORD_S3_BUCKET=nightcord-example
NIGHTCORD_S3_REGION=us-east-1
NIGHTCORD_S3_PREFIX=attachments
```

Amazon S3 默认按区域选择服务地址。使用 MinIO 等兼容服务时，按服务商要求设置 `NIGHTCORD_S3_ENDPOINT` 和 `NIGHTCORD_S3_PATH_STYLE`。例如，同一 Docker 网络内的测试服务可用 `http://minio:9000` 和 `true`。公网端点请用 HTTPS。Compose 只启动 Nightcord。

应用使用 [AWS SDK 默认凭证链](https://docs.aws.amazon.com/sdk-for-java/latest/developer-guide/credentials-chain.html)。可使用容器可访问的角色凭证，或在运行环境中提供 `AWS_ACCESS_KEY_ID` 和 `AWS_SECRET_ACCESS_KEY`。使用临时凭证时还需要 `AWS_SESSION_TOKEN`。Compose 已转发这些变量。请勿将密钥提交到仓库或提供给评论组件。

授权应用对目标前缀执行 [`s3:PutObject`、`s3:GetObject` 和 `s3:DeleteObject`](https://docs.aws.amazon.com/AmazonS3/latest/userguide/using-with-s3-policy-actions.html)。若需要 Amazon S3 明确返回对象缺失的 404，注意 [HeadObject 对 `s3:ListBucket` 的权限要求](https://docs.aws.amazon.com/AmazonS3/latest/API/API_HeadObject.html)。

首次构建执行 `docker compose up -d --build --wait`。仅修改运行参数时执行 `docker compose up -d --wait`。按[上传示例](management.md#给一条评论添加附件)提交测试文件，在桶中检查 `attachments/<附件 UUID>`，再验证审核、访问和删除。兼容服务还需验证[条件写入](development/storage.md#接入对象存储)。应用健康检查不会代替这些读写测试。

## 直接使用 docker run

也可以单独运行镜像。下面用 PowerShell 7 在终端输入 GitHub 凭证，通过 `-e 变量名` 传给容器。请确保同一宿主机端口只运行一个实例。

```powershell
docker build -t nightcord:local .
$env:GITHUB_CLIENT_ID = Read-Host 'GitHub Client ID'
$env:GITHUB_CLIENT_SECRET = Read-Host 'GitHub Client Secret' -MaskInput
docker run -d --name nightcord -p 127.0.0.1:8080:8080 `
  -v nightcord-data:/data `
  -e SPRING_PROFILES_ACTIVE=sqlite,github `
  -e NIGHTCORD_ALLOWED_ORIGINS=http://127.0.0.1:4000 `
  -e GITHUB_CLIENT_ID -e GITHUB_CLIENT_SECRET nightcord:local
Remove-Item Env:GITHUB_CLIENT_SECRET
```

也可以把上面的所有 `-e` 参数换成 [`--env-file .env`](https://docs.docker.com/reference/cli/docker/container/run/#env)。使用每行一个 `名称=值` 的纯文本，直接运行时端口由 `-p` 控制。若后续要修改环境变量，请用同一个数据卷重新创建容器。

### 保护凭证

请勿把密钥写入 Dockerfile、构建参数或博客脚本。根目录的 `.env` 已被 Git 忽略。拥有 Docker 管理权限的人可以查看容器环境变量。若希望密钥不出现在容器环境中，可将 `GITHUB_CLIENT_SECRET=实际密钥` 等配置放在仓库外的专用文件中，去掉对应的环境变量，并在镜像名前加上以下只读挂载参数。请确保容器用户能读取该文件。

```powershell
--mount "type=bind,source=$HOME/nightcord.properties,target=/app/config/application.properties,readonly"
```

## 数据与数据库

- Compose 的 `data` 卷挂载到 `/data`，默认保存 `nightcord.db`、SQLite 日志和 `files/` 附件目录。执行 `docker compose down` 会保留数据，添加 `-v` 会删除卷。备份前先停服务，再备份整个卷。使用 S3 时还需单独备份桶中对象。
- 首次启动使用新卷，不会导入本地开发库。Compose 默认的项目卷和上面 `docker run` 的 `nightcord-data` 是两个独立的卷。不要让多个实例同时写入同一个 SQLite 库。
- 连接已有 MySQL 或 PostgreSQL 时，将 `sqlite` 改为 `mysql` 或 `postgres`，设置 `DB_URL`、`DB_USERNAME`、`DB_PASSWORD` 和 `ADMIN_PASSWORD`。数据库需单独备份。更换数据库不影响附件的存储位置。
- 容器内的 `localhost` 指向容器本身。同一 Docker 网络可以使用数据库服务名。连接 [Docker Desktop 宿主机](https://docs.docker.com/desktop/features/networking/)上的数据库可用 `jdbc:mysql://host.docker.internal:3306/nightcord` 或 `jdbc:postgresql://host.docker.internal:5432/nightcord`。确认目标库后按照[建表和升级说明](../README.md#mysql-与-postgresql)设置 `DB_INIT_MODE`。
