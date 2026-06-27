package com.fhg.analytics.security;

import com.fhg.analytics.client.AuthServiceClient;
import com.fhg.analytics.dto.UserInfoResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.stream.Collectors;

@Service
public class CustomUserDetailsService implements UserDetailsService {
    private static final Logger logger = LoggerFactory.getLogger(CustomUserDetailsService.class);

    private final AuthServiceClient authServiceClient;

    public CustomUserDetailsService(AuthServiceClient authServiceClient) {
        this.authServiceClient = authServiceClient;
    }

    @Override
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
        try {
            UserInfoResponse userInfo = authServiceClient.getUserByUsername(username);
            
            List<SimpleGrantedAuthority> authorities = userInfo.roles().stream()
                    .map(role -> new SimpleGrantedAuthority("ROLE_" + role))
                    .collect(Collectors.toList());
            
            return new User(
                    userInfo.username(),
                    "", // 密码由auth-service验证。这里不需要
                    authorities
            );
        } catch (feign.FeignException.NotFound e) {
            logger.warn("User not found: {}", username);
            throw new UsernameNotFoundException("User not found with username: " + username);
        } catch (Exception e) {
            logger.error("Error loading user details: {}", username, e);
            throw new UsernameNotFoundException("Error loading user: " + username, e);
        }
    }
}
