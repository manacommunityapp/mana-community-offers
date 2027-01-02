package com.manacommunity.api.user.service;

import com.manacommunity.common.exception.ResourceNotFoundException;
import com.manacommunity.common.model.Community;
import com.manacommunity.common.user.model.AppUser;
import com.manacommunity.common.user.repository.AppUserRepository;
import com.manacommunity.common.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class LoggedInUserService {

    private final AppUserRepository userRepository;

    public AppUser resolve(UserPrincipal principal) {
        if (principal == null) {
            throw new ResourceNotFoundException("User", "principal", "null");
        }
        if (principal.getUser() != null) {
            return principal.getUser();
        }
        return userRepository.findById(principal.getId())
                .orElseGet(() -> {
                    Community c = principal.getCommunityId() != null
                            ? Community.builder().id(principal.getCommunityId()).build()
                            : null;
                    return AppUser.builder()
                            .id(principal.getId())
                            .email(principal.getUsername())
                            .community(c)
                            .build();
                });
    }
}
