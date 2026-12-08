//package com.dc.chatclient;
//
//import org.springframework.ai.tool.annotation.Tool;
//import org.springframework.ai.tool.annotation.ToolParam;
//import org.springframework.beans.factory.annotation.Value;
//import org.springframework.core.io.FileSystemResource;
//import org.springframework.http.MediaType;
//import org.springframework.http.client.JdkClientHttpRequestFactory;
//import org.springframework.http.client.MultipartBodyBuilder;
//import org.springframework.stereotype.Service;
//import org.springframework.web.client.RestClient;
//import org.springframework.web.client.RestClientException;
//import org.springframework.web.client.RestClientResponseException;
//
//import java.io.IOException;
//import java.io.InputStream;
//import java.net.URI;
//import java.net.http.HttpClient;
//import java.nio.file.Files;
//import java.nio.file.Path;
//import java.time.Duration;
//import java.util.Arrays;
//import java.util.Base64;
//import java.util.List;
//import java.util.Map;
//
//@Service
//public class ImageTools111 {
//
//    private final RestClient client;
//    private final String baseUrl;
//    private final String key;
//    private final String model;
//
//    public ImageTools111(@Value("${skill.image.url}") String url,
//                         @Value("${skill.image.key}") String key,
//                         @Value("${skill.image.model}") String model) {
//        // 兼容 API 基址，以及已经包含生图或改图路径的配置。
//        this.baseUrl = url.strip().replaceFirst("/+$", "").replaceFirst("/images/(generations|edits)$", "");
//        this.key = key.strip();
//        this.model = model;
//        HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
//        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
//        factory.setReadTimeout(Duration.ofMinutes(3));
//        this.client = RestClient.builder().requestFactory(factory).build();
//    }
//
//    @Tool(description = "根据文字描述生成一张新图。成功时返回本地绝对路径或服务提供的图片链接，失败时返回原因。")
//    public String generateImage(
//            @ToolParam(description = "目标画面的主体、风格、构图和需要逐字显示的文字") String prompt,
//            @ToolParam(required = false, description = "输出宽高，如横版 1536x1024。省略时使用 auto") String size) {
//        Map<String, Object> body = Map.of("model", model, "prompt", prompt, "n", 1, "size", sizeOrAuto(size));
//        return request("/images/generations", MediaType.APPLICATION_JSON, body);
//    }
//
//    @Tool(description = "上传一张本地原图并生成修改版，适用于换背景、改风格和继续编辑。成功时返回新图的本地绝对路径或图片链接，失败时返回原因。")
//    public String editImage(
//            @ToolParam(description = "对原图的修改要求，以及需要保留的内容") String prompt,
//            @ToolParam(description = "本地原图的绝对路径或相对于 CLI 工作目录的路径。支持小于 50 MB 的 PNG、JPEG、WebP") String imagePath,
//            @ToolParam(required = false, description = "修改后的输出宽高，如方形 1024x1024。省略时使用 auto") String size) {
//        Path source = Path.of(imagePath);
//        try {
//            if (!Files.isRegularFile(source) || Files.size(source) >= 50_000_000) {
//                return "请选择一张小于 50 MB 的本地 PNG、JPEG 或 WebP 图片。";
//            }
//            try (InputStream input = Files.newInputStream(source)) {
//                String format = imageFormat(input.readNBytes(12));
//                if (format == null) {
//                    return "原图格式无法识别，请提供 PNG、JPEG 或 WebP。";
//                }
//                MultipartBodyBuilder body = new MultipartBodyBuilder();
//                body.part("image", new FileSystemResource(source), MediaType.parseMediaType("image/" + format));
//                body.part("prompt", prompt);
//                body.part("model", model);
//                body.part("size", sizeOrAuto(size));
//                body.part("n", "1");
//                return request("/images/edits", MediaType.MULTIPART_FORM_DATA, body.build());
//            }
//        } catch (IOException ex) {
//            return "无法读取原图，请检查文件路径与读取权限。";
//        }
//    }
//
//    private static String sizeOrAuto(String size) {
//        return size == null || size.isBlank() ? "auto" : size;
//    }
//
//    private String request(String endpoint, MediaType contentType, Object body) {
//        if (key.isEmpty()) {
//            return "请在本地配置 skill.image.key 或环境变量 SKILL_IMAGE_KEY 后重启 CLI。";
//        }
//        try {
//            ImageResponse response = client.post().uri(URI.create(baseUrl + endpoint))
//                    .headers(headers -> headers.setBearerAuth(key))
//                    .contentType(contentType).body(body).retrieve().body(ImageResponse.class);
//            if (response == null || response.data() == null || response.data().isEmpty() || response.data().getFirst() == null) {
//                return "图像服务未返回图片。";
//            }
//            return saveResult(response.data().getFirst());
//        } catch (RestClientResponseException ex) {
//            return "图像服务返回 HTTP " + ex.getStatusCode().value() + "，请检查图像接口、密钥、模型和额度。";
//        } catch (RestClientException | IllegalArgumentException ex) {
//            return "图像请求或响应解析失败，请检查 skill.image.url 和服务状态。";
//        } catch (IOException ex) {
//            return "图像已返回，写入 output 目录失败，请检查写入权限和磁盘空间。";
//        }
//    }
//
//    private static String saveResult(ImageData data) throws IOException {
//        if (data.b64_json() == null || data.b64_json().isBlank()) {
//            if (data.url() != null) {
//                URI uri = URI.create(data.url());
//                if (uri.getHost() != null && ("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))) {
//                    return uri.toString();
//                }
//            }
//            return "图像服务没有返回图片数据或有效链接。";
//        }
//        byte[] bytes = Base64.getDecoder().decode(data.b64_json());
//        String format = imageFormat(bytes);
//        if (format == null) {
//            return "返回的数据不是可识别的 PNG、JPEG 或 WebP 图片。";
//        }
//        Path directory = Files.createDirectories(Path.of("output"));
//        Path image = Files.createTempFile(directory, "image-", "." + format);
//        try {
//            Files.write(image, bytes);
//        } catch (IOException ex) {
//            Files.deleteIfExists(image);
//            throw ex;
//        }
//        return image.toAbsolutePath().toString();
//    }
//
//    private static String imageFormat(byte[] bytes) {
//        if (bytes.length < 12) {
//            return null;
//        }
//        if (Arrays.equals(bytes, 0, 8, new byte[]{(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10}, 0, 8)) {
//            return "png";
//        }
//        if (bytes[0] == (byte) 0xff && bytes[1] == (byte) 0xd8 && bytes[2] == (byte) 0xff) {
//            return "jpeg";
//        }
//        if (bytes[0] == 'R' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == 'F'
//                && bytes[8] == 'W' && bytes[9] == 'E' && bytes[10] == 'B' && bytes[11] == 'P') {
//            return "webp";
//        }
//        return null;
//    }
//
//    private record ImageResponse(List<ImageData> data) {}
//
//    private record ImageData(String b64_json, String url) {}
//}
