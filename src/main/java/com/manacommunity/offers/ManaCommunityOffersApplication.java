package com.manacommunity.offers;

import com.manacommunity.common.exception.GlobalExceptionHandler;
import com.manacommunity.common.security.JwtKeyStore;
import com.manacommunity.common.security.JwtTokenProvider;
import com.manacommunity.common.security.RestAccessDeniedHandler;
import com.manacommunity.common.security.RestAuthenticationEntryPoint;
import com.manacommunity.common.util.SecurityErrorWriter;
import org.springframework.context.annotation.Import;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableJpaAuditing
@EnableScheduling
@Import({
        GlobalExceptionHandler.class,
        JwtKeyStore.class,
        JwtTokenProvider.class,
        RestAuthenticationEntryPoint.class,
        RestAccessDeniedHandler.class,
        SecurityErrorWriter.class
})
public class ManaCommunityOffersApplication {

    public static void main(String[] args) {
        SpringApplication.run(ManaCommunityOffersApplication.class, args);
    }
}
