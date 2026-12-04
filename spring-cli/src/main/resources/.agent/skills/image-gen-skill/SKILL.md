---
name: image-gen-skill
description: 通过系统 Shell 向 OpenAI 或第三方兼容图像接口发送请求。用户说“生图”“画一张”“做张海报”时文生图；说“改图”“换背景”“把这张改成水彩”“继续改刚才那张”时基于本地原图编辑。
---

# 通过 Shell 生成和修改图片

`generateImage` 和 `editImage` 是本技能的两种操作名。执行时使用 CLI 已有的 Shell 执行能力，按下面的模板直接发送一次 HTTP POST。用户只要提示词或询问配置时直接回答文本；用户点名 Qwen Image MCP 时走其指定的服务。

## 触发词、参数与请求

| 操作 | 触发词 | 输入 | 实际 HTTP 请求 |
| --- | --- | --- | --- |
| `generateImage` | 画一张、生图、做张封面、生成商品效果图 | 必填 `prompt`；可选 `size` | 向 `/images/generations` 发送 JSON，包含 `model`、`prompt`、`size`、`n=1` 和 `output_format=png` |
| `editImage` | 改图、换背景、去掉图中文字、接着改刚才那张 | 必填 `prompt` 和 `imagePath`；可选 `size` | 向 `/images/edits` 发送 multipart 表单，同样传入上述字段，并以 `image` 字段上传原图二进制 |

`size` 按宽×高填写：横版 `1536x1024`，竖版 `1024x1536`，方形 `1024x1024`，省略时使用 `auto`。编辑使用一张小于 50 MB 的本地 PNG、JPEG 或 WebP。若只有远程链接或无法确定要编辑哪一张，请用户提供本地原图路径。

CLI 将 Spring 解析后的 `skill.image.url`、`skill.image.key`、`skill.image.model` 作为 `SKILL_IMAGE_URL`、`SKILL_IMAGE_KEY`、`SKILL_IMAGE_MODEL` 传给 Shell。请求使用对应地址和 Bearer 密钥。命令中引用变量；勿打印环境、请求头或完整响应。

生图和改图都将本地结果保存到 `SKILL_IMAGE_OUTPUT_DIR`。CLI 启动时将其设为“进程工作目录/output”的绝对路径，即使 Shell 随后进入技能目录，也使用这个地址。

## 案例与调用准备

用文件写入能力把本次参数保存到工作目录下一个未占用的 UTF-8 JSON 文件。下文以 `image-request.json` 为例。将用户文字作为 JSON 字符串写入，保留要求显示在图中的原文。每次选择一种操作和一套系统命令。

**生成海报**　用户说“画一张竖版书店海报，暖黄色灯光，标题写‘深夜书房’”。本次参数为：

```json
{"operation":"generateImage","prompt":"竖版独立书店海报，暖黄色灯光从临街橱窗透出，画面上方清晰排印中文标题“深夜书房”。","size":"1024x1536"}
```

**给本地商品图换背景**　用户说“把 photos/cup.png 的背景换成浅灰色，做成方图。杯身商标别动”。本次参数为：

```json
{"operation":"editImage","imagePath":"photos/cup.png","prompt":"仅将背景换成浅灰色，保留杯身颜色、文字和商标。","size":"1024x1024"}
```

**连续改图**　用户说“刚才那张背景再暗一点”。选择 `editImage`，将上一轮返回的实际本地路径填入 `imagePath`，将 `prompt` 写为“仅调暗当前版本的背景，保留杯身和原有构图”。若用户只说“帮我写生图提示词，我自己生成”，直接给出提示词即可。

## Bash 请求

在有 Bash、curl、jq、file 和 base64 的系统执行以下命令。将 Shell 执行超时设为至少 190 秒，以覆盖 HTTP 请求的 180 秒超时。

```bash
set -euo pipefail
: "${SKILL_IMAGE_KEY:?请配置 skill.image.key}"
: "${SKILL_IMAGE_OUTPUT_DIR:?请重启 CLI 以获取图片保存目录}"
request=image-request.json
base=${SKILL_IMAGE_URL%/}
base=${base%/images/generations}
base=${base%/images/edits}
reply=$(mktemp)
trap 'rm -f -- "$reply"' EXIT
post() {
  printf 'Authorization: Bearer %s\n' "$SKILL_IMAGE_KEY" |
    curl -q -fsS --connect-timeout 10 --max-time 180 -H @- -o "$reply" "$@"
}
case "$(jq -er '.operation' "$request")" in
  generateImage)
    body=$(jq -ce --arg model "$SKILL_IMAGE_MODEL" '{model:$model,prompt:.prompt,size:(.size // "auto"),n:1,output_format:"png"}' "$request")
    post -H 'Content-Type: application/json' --data-raw "$body" "$base/images/generations"
    ;;
  editImage)
    src=$(jq -er '.imagePath' "$request")
    [[ -f "$src" && $(wc -c < "$src") -lt 50000000 ]] || { echo '请检查原图路径和大小' >&2; exit 1; }
    mime=$(file -b --mime-type -- "$src")
    case "$mime" in image/png|image/jpeg|image/webp) ;; *) echo '原图需为 PNG、JPEG 或 WebP' >&2; exit 1;; esac
    # curl 的表单文件名语法要求引号和反斜线转义。
    src=${src//\\/\\\\}
    src=${src//\"/\\\"}
    post -F "image=@\"$src\";type=$mime" --form-string "prompt=$(jq -er '.prompt' "$request")" \
      --form-string "model=$SKILL_IMAGE_MODEL" --form-string "size=$(jq -r '.size // "auto"' "$request")" \
      -F n=1 -F output_format=png "$base/images/edits"
    ;;
  *) echo '未知图片操作' >&2; exit 1 ;;
esac
if jq -e '.data[0].b64_json | type == "string" and length > 0' "$reply" >/dev/null; then
  mkdir -p -- "$SKILL_IMAGE_OUTPUT_DIR"
  dir=$(mktemp -d "$SKILL_IMAGE_OUTPUT_DIR/image-XXXXXXXX")
  jq -jr '.data[0].b64_json' "$reply" | base64 -d > "$dir/result.png"
  test -s "$dir/result.png" && printf '%s\n' "$dir/result.png"
else
  jq -er '.data[0].url | select(type == "string" and test("^https?://"))' "$reply"
fi
```

## Windows PowerShell 请求

Windows 上 CLI 的 Shell 默认使用 `cmd.exe`。将以下代码保存为本次临时 `.ps1` 文件，并通过 `powershell.exe -NoProfile -File "<脚本路径>"` 执行。脚本适用于 Windows PowerShell 5.1 和 PowerShell 7，使用 .NET HTTP 客户端直接提交 JSON 或 multipart。

```powershell
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Net.Http
if (!$env:SKILL_IMAGE_KEY) { throw 'Missing skill.image.key' }
if (!$env:SKILL_IMAGE_OUTPUT_DIR) { throw 'Restart CLI to initialize the image output directory' }
$r = Get-Content -Raw -Encoding UTF8 -LiteralPath 'image-request.json' | ConvertFrom-Json
$base = $env:SKILL_IMAGE_URL.TrimEnd('/') -replace '/images/(generations|edits)$',''
$fields = [ordered]@{ model=$env:SKILL_IMAGE_MODEL; prompt=$r.prompt; size=$r.size; n=1; output_format='png' }
if (!$fields.size) { $fields.size = 'auto' }
$handler = [Net.Http.HttpClientHandler]::new()
$handler.AllowAutoRedirect = $false
$http = [Net.Http.HttpClient]::new($handler)
$http.Timeout = [TimeSpan]::FromSeconds(180)
$http.DefaultRequestHeaders.Authorization = [Net.Http.Headers.AuthenticationHeaderValue]::new('Bearer', $env:SKILL_IMAGE_KEY)
try {
    switch ($r.operation) {
        'generateImage' {
            $uri = "$base/images/generations"
            $body = [Net.Http.StringContent]::new(($fields | ConvertTo-Json -Compress), [Text.Encoding]::UTF8, 'application/json')
        }
        'editImage' {
            $uri = "$base/images/edits"
            $file = Get-Item -LiteralPath $r.imagePath
            $mime = @{'.png'='image/png';'.jpg'='image/jpeg';'.jpeg'='image/jpeg';'.webp'='image/webp'}[$file.Extension.ToLowerInvariant()]
            if (!$mime -or $file.Length -ge 50000000) { throw 'Expected a PNG, JPEG or WebP under 50 MB' }
            $body = [Net.Http.MultipartFormDataContent]::new()
            $part = [Net.Http.StreamContent]::new($file.OpenRead())
            $part.Headers.ContentType = [Net.Http.Headers.MediaTypeHeaderValue]::new($mime)
            $body.Add($part, 'image', $file.Name)
            foreach ($name in $fields.Keys) { $body.Add([Net.Http.StringContent]::new([string]$fields[$name]), $name) }
        }
        default { throw 'Unknown image operation' }
    }
    $response = $http.PostAsync($uri, $body).GetAwaiter().GetResult()
    if (!$response.IsSuccessStatusCode) { throw "Images API HTTP $([int]$response.StatusCode)" }
    $result = ($response.Content.ReadAsStringAsync().GetAwaiter().GetResult() | ConvertFrom-Json).data[0]
    if ($result.b64_json) {
        $bytes = [Convert]::FromBase64String($result.b64_json)
        $dir = [IO.Directory]::CreateDirectory($env:SKILL_IMAGE_OUTPUT_DIR)
        $path = Join-Path $dir.FullName ("image-" + [Guid]::NewGuid() + ".png")
        [IO.File]::WriteAllBytes($path, $bytes)
        $path
    } elseif ($result.url -match '^https?://') { $result.url }
    else { throw 'No image returned' }
} finally {
    if ($response) { $response.Dispose() }
    if ($body) { $body.Dispose() }
    $http.Dispose()
}
```

结束后清理本次创建的临时参数文件与脚本。成功时交付实际路径或服务返回的图片链接。失败时说明 HTTP 状态码或本地错误；超时后先报告结果未知，避免重复提交收费请求。
