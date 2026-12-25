package io.github.aaaasssddf.nightcord.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;

import java.net.URI;
import java.time.Duration;

/** 仅在选中 S3 存储时初始化客户端，凭证由 SDK 默认凭证链提供。 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "nightcord.storage.type", havingValue = "s3")
public class S3StorageConfig {
    @Bean(destroyMethod = "close")
    public S3Client s3Client(@Value("${nightcord.storage.s3.region}") String region,
                             @Value("${nightcord.storage.s3.endpoint}") String endpoint,
                             @Value("${nightcord.storage.s3.path-style}") boolean pathStyle) {
        if (region.isBlank()) throw new IllegalArgumentException("S3 区域不能为空");

        var builder = S3Client.builder()
                .region(Region.of(region.strip()))
                .forcePathStyle(pathStyle)
                .overrideConfiguration(options -> options
                        .apiCallAttemptTimeout(Duration.ofSeconds(20))
                        .apiCallTimeout(Duration.ofSeconds(60)));
        if (!endpoint.isBlank()) {
            URI uri = URI.create(endpoint.strip());
            if (!("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))
                    || uri.getHost() == null || uri.getUserInfo() != null
                    || uri.getQuery() != null || uri.getFragment() != null) {
                throw new IllegalArgumentException("S3 端点必须是无凭据、查询参数和片段的 HTTP(S) 地址");
            }
            builder.endpointOverride(uri);
        }
        return builder.build();
    }
}
