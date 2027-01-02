package com.manacommunity.api.media.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Slf4j
@Service
public class S3MediaGateway {
    public void deleteObject(String bucket, String key) {
        log.debug("Stub S3 deleteObject bucket={} key={}", bucket, key);
    }
}
