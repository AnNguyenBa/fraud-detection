package com.fraud.detection.backend.service;

import com.fraud.detection.backend.exception.ResourceNotFoundException;
import com.fraud.detection.backend.model.dto.response.UserInfoResponse;
import com.fraud.detection.backend.model.entity.AppUser;
import com.fraud.detection.backend.repository.AppUserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class UserService {

    private final AppUserRepository appUserRepository;

    @Transactional(readOnly = true)
    public List<UserInfoResponse> getAllUsers() {
        return appUserRepository.findAll().stream()
                .map(this::toDto)
                .toList();
    }

    @Transactional(readOnly = true)
    public UserInfoResponse getProfile(String username) {
        AppUser user = appUserRepository.findByUsername(username)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy người dùng: " + username));
        return toDto(user);
    }

    private UserInfoResponse toDto(AppUser user) {
        return new UserInfoResponse(user.getId(), user.getUsername(), user.getRole());
    }
}
