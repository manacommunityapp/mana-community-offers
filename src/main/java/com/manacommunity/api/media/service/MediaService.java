package com.manacommunity.api.media.service;

import com.manacommunity.api.media.dto.PresignedUploadRequest;
import com.manacommunity.api.media.dto.PresignedUrlResponse;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.UUID;

@Service
public class MediaService {
    public PresignedUrlResponse generatePresignedUploadUrl(PresignedUploadRequest req, Long userId) {
        UUID sid = UUID.randomUUID();
        String key = (req.getModule() != null ? req.getModule().name().toLowerCase() : "general")
                + "/" + req.getCommunityId() + "/" + sid + "-" + req.getOriginalFileName();
        return PresignedUrlResponse.builder()
                .sessionId(sid)
                .presignedUploadUrl("/api/media/presigned-upload/stub/" + sid)
                .httpMethod("PUT")
                .s3Key(key)
                .contentType(req.getMimeType())
                .expiresAt(OffsetDateTime.now().plusMinutes(15))
                .build();
    }
}
