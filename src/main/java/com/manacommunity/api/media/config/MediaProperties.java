package com.manacommunity.api.media.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Data
@Component
@ConfigurationProperties(prefix = "app.media")
public class MediaProperties {
    private S3 s3 = new S3();
    private String cdnBaseUrl = "";

    @Data
    public static class S3 {
        private String bucket = "mana-community-media";
    }
}
