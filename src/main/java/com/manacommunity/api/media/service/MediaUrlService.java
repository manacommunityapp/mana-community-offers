package com.manacommunity.api.media.service;

import org.springframework.stereotype.Service;

@Service
public class MediaUrlService {
    public String resolveStoredUrl(String objectKey) {
        if (objectKey == null || objectKey.isBlank()) {
            return objectKey;
        }
        return objectKey.startsWith("http") ? objectKey : "/api/media/files/" + objectKey;
    }
}
