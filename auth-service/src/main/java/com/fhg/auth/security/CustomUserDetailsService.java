package com.fhg.auth.security;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fhg.auth.entity.SysPermissionEntity;
import com.fhg.auth.entity.SysRoleEntity;
import com.fhg.auth.entity.SysUserEntity;
import com.fhg.auth.mapper.SysPermissionMapper;
import com.fhg.auth.mapper.SysRoleMapper;
import com.fhg.auth.mapper.SysUserMapper;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

@Service
public class CustomUserDetailsService implements UserDetailsService {

    private final SysUserMapper sysUserMapper;
    private final SysRoleMapper sysRoleMapper;
    private final SysPermissionMapper sysPermissionMapper;

    public CustomUserDetailsService(
            SysUserMapper sysUserMapper,
            SysRoleMapper sysRoleMapper,
            SysPermissionMapper sysPermissionMapper
    ) {
        this.sysUserMapper = sysUserMapper;
        this.sysRoleMapper = sysRoleMapper;
        this.sysPermissionMapper = sysPermissionMapper;
    }

    @Override
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
        SysUserEntity userEntity = sysUserMapper.selectOne(
                new LambdaQueryWrapper<SysUserEntity>().eq(SysUserEntity::getUsername, username)
        );

        if (userEntity == null) {
            throw new UsernameNotFoundException("User not found with username: " + username);
        }

        List<SimpleGrantedAuthority> authorities = new ArrayList<>();
        List<SysRoleEntity> roles = sysRoleMapper.findByUserId(userEntity.getId());
        if (roles.isEmpty()) {
            authorities.add(new SimpleGrantedAuthority("ROLE_" + userEntity.getRole()));
        } else {
            roles.forEach(role -> authorities.add(new SimpleGrantedAuthority("ROLE_" + role.getRoleKey())));
        }
        List<SysPermissionEntity> permissions = sysPermissionMapper.findByUserId(userEntity.getId());
        permissions.forEach(permission -> authorities.add(new SimpleGrantedAuthority(permission.getPermCode())));

        return new User(userEntity.getUsername(), userEntity.getPassword(), authorities);
    }
}
