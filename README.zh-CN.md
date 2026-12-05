# DC Market Java SDK

[English](README.md) · 简体中文

通过 `DcMarket` 可以生成和编辑图片、生成和续写视频，也可以查询可用模型、账户余额与用量。SDK 支持 JDK 8 及以上版本。异步方法以 `Async` 结尾，返回 `CompletableFuture<T>`。

## 安装

在 SDK 项目根目录执行 `mvn install`，然后在应用的 `pom.xml` 中添加依赖。

```xml
<dependency>
  <groupId>com.dcaidc</groupId>
  <artifactId>dcmarket-java</artifactId>
  <version>0.1.0</version>
</dependency>
```

## 快速开始

设置环境变量 `DCMARKET_API_KEY`。以下程序生成一张图片并打印下载地址。

```java
import com.dcaidc.dcmarket.DcMarket;
import com.dcaidc.dcmarket.ImageRequest;
import com.dcaidc.dcmarket.ImageResult;

public class Quickstart {
    public static void main(String[] args) {
        try (DcMarket dc = DcMarket.create()) {
            ImageResult image = dc.images().generate(
                    ImageRequest.of("gpt-image-2", "窗边木桌上的白瓷咖啡杯").responseFormat("url"));
            System.out.println(image.data().get(0).url());
        }
    }
}
```

默认 API 地址为 `https://market.dcaidc.com/v1`，单个请求的默认超时为 5 分钟。通过 `DcMarket.builder()` 可设置 `apiKey(String)`、`baseUrl(URI)` 和 `timeout(Duration)`。在服务中复用一个客户端，应用退出时调用 `close()` 释放连接。

## 图片编辑

本地图片和蒙版使用 `Path`，按需流式上传。对远程图片可直接传入 URL。多张参考图可用 `files(List<Path>)` 或 `images(List<String>)` 按顺序指定。蒙版与图片应使用相同的输入方式。

```java
ImageResult edited = dc.images().edit(
        ImageRequest.of("gpt-image-2", "把杯身改为深蓝色，保留白色把手")
                .image(java.nio.file.Paths.get("mug.png"))
                .mask(java.nio.file.Paths.get("mask.png"))
                .responseFormat("url"));
```

需要 Base64 数据时，设置 `responseFormat("b64_json")`，通过 `result.data().get(0).b64Json()` 读取。

## 视频任务

将参考图地址交给 `referenceImages`，用 `Resolution` 和 `AspectRatio` 指定分辨率和画面比例。提交后保存任务 ID，可用于恢复查询。

```java
VideoRequest request = VideoRequest.builder("grok-imagine-video-1.5")
        .prompt("镜头缓慢绕参考图中的咖啡杯移动")
        .referenceImages(java.util.Collections.singletonList(edited.data().get(0).url()))
        .resolution(Resolution.P720).aspectRatio(AspectRatio.R9_16)
        .duration(5).build();

VideoTask task = dc.videos().generate(request);
System.out.println(task.id());
VideoTask done = task.waitForCompletion(java.time.Duration.ofMinutes(10), java.time.Duration.ofSeconds(5));
java.net.URI url = done.url() != null ? done.url() : dc.videos().contentUrl(done.id());
```

| 用途 | 方法 |
| --- | --- |
| 参考素材 | `referenceImages`、`referenceVideos`、`referenceAudios` 分别接收有序的 URL 列表。使用参考音频时，选择支持音频输入的模型。 |
| 首尾帧和音轨 | `firstFrameImage`、`lastFrameImage` 指定帧图像，`generateAudio` 控制输出音轨。 |
| 尺寸与时长 | `resolution`、`aspectRatio` 或 `size` 设置画面规格，`duration` 的单位为秒。支持的参数取决于模型。 |
| 编辑和续写 | 通过 `video(sourceUrl)` 指定源视频，调用 `dc.videos().edit(request)` 或 `extend(request)`。续写的 `duration` 表示新增时长。 |
| 查询与下载 | `dc.videos().get(id)` 查询进度。`contentUrl(id)` 获取签名地址，可直接用普通 HTTP 客户端下载。 |

## 异步调用

用 `thenCompose` 串联提交与等待，让调用方决定何时读取结果。客户端的生命周期应覆盖整条异步调用链。

```java
java.util.concurrent.CompletableFuture<VideoTask> result = dc.videos()
        .generateAsync(request)
        .thenCompose(task -> {
            System.out.println(task.id());
            return task.waitForCompletionAsync();
        });
```

## 模型与账户查询

`dc.models().list()` 返回当前 API Key 可用的模型，`dc.models().get(modelId)` 查询单个模型。账户接口需在控制台「API Key 管理 → 访问 & 安全 → OpenAPI 查询」开启查询权限，数据范围为当前 Key 所属账户。

```java
com.fasterxml.jackson.databind.JsonNode models = dc.models().list();
java.math.BigDecimal available = new java.math.BigDecimal(dc.account().balance().get("available").asText());
com.fasterxml.jackson.databind.JsonNode keys = dc.account().keys(1, 20);
java.time.LocalDate end = java.time.LocalDate.now(java.time.ZoneOffset.ofHours(8));
java.time.LocalDate start = end.minusDays(6);
com.fasterxml.jackson.databind.JsonNode usage = dc.account().usageSummary(start, end, "model");
com.fasterxml.jackson.databind.JsonNode records = dc.account().usageRecords(start, end, "gpt-image-2", 1, 20);
```

金额单位为元，返回值保留十进制字符串。日期按东八区自然日统计，含首尾最多 92 天。汇总支持 `day` 和 `model`。密钥列表和调用明细从第 1 页起，每页最多 100 条。

## 错误处理

| 异常 | 含义 |
| --- | --- |
| `ApiException` | API 返回 HTTP 错误。用 `statusCode()`、`code()`、`requestId()` 排查。例如 HTTP 403 和 `platform_openapi_not_enabled` 表示密钥尚未开启账户查询权限。 |
| `NetworkException` | 网络请求中断或超时。提交结果不明确时，可先查调用记录再决定是否重新提交。 |
| `ProtocolException` | 返回数据无法解析，或缺少 SDK 所需的字段。 |
| `TaskTimeoutException` | 本地等待超时，任务仍可能继续运行。用原任务 ID 调用 `dc.videos().get(id).waitForCompletion()` 恢复。 |
| `TaskFailedException` | 平台报告任务失败，可读取任务 ID 和错误详情。 |

## 完整示例

[MediaExample.java](examples/MediaExample.java) 演示生成商品图、修改颜色、生成视频并输出签名地址。设置 `AUDIO_URL` 后，示例会选择支持参考音频的 Seedance 模型。当前 API Key 需有权调用所选模型。

在项目根目录执行以下命令（macOS 或 Linux）。

```sh
mvn package dependency:build-classpath -Dmdep.outputFile=target/classpath.txt -DincludeScope=runtime
javac -encoding UTF-8 -cp "target/classes:$(cat target/classpath.txt)" -d target examples/MediaExample.java
java -cp "target:target/classes:$(cat target/classpath.txt)" MediaExample
```

恢复已有任务时，在最后一条命令末尾附上任务 ID。

## 许可证

[Apache License 2.0](LICENSE)
