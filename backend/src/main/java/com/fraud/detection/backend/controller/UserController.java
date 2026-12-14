package com.fraud.detection.backend.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;


@RestController
@RequestMapping("/api/users")
@RequiredArgsConstructor
public class UserController {

    @GetMapping
    @PreAuthorize("hasRole('QUAN_LY')")
    public ResponseEntity<?> getAllUsers() {
        // Chỉ QUAN_LY được truy cập
        return ResponseEntity.ok().build();
    }

    @GetMapping("/profile")
    @PreAuthorize("hasAnyRole('QUAN_LY', 'NHAN_VIEN')")
    public ResponseEntity<?> getProfile() {
        // Cả hai vai trò được truy cập
        return ResponseEntity.ok().build();
    }
}
