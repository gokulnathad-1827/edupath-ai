package com.edupath.edupathservice.service.impl;

import com.edupath.edupathservice.dto.NotificationDTO;
import com.edupath.edupathservice.entity.Notification;
import com.edupath.edupathservice.entity.User;
import com.edupath.edupathservice.exception.ResourceNotFoundException;
import com.edupath.edupathservice.repository.NotificationRepository;
import com.edupath.edupathservice.repository.UserRepository;
import com.edupath.edupathservice.security.CurrentUserAccessService;
import com.edupath.edupathservice.service.NotificationService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional
public class NotificationServiceImpl implements NotificationService {

    private final NotificationRepository notificationRepository;
    private final UserRepository userRepository;
    private final CurrentUserAccessService accessService;

    private NotificationDTO toDTO(Notification entity) {
        if (entity == null) return null;
        String content = entity.getText() != null && !entity.getText().trim().isEmpty()
                ? entity.getText().trim()
                : (entity.getMessage() != null && !entity.getMessage().trim().isEmpty()
                    ? entity.getMessage().trim()
                    : (entity.getTitle() != null ? entity.getTitle().trim() : "Notification"));

        return NotificationDTO.builder()
                .id(entity.getId())
                .title(entity.getTitle() != null ? entity.getTitle() : content)
                .text(content)
                .message(content)
                .type(entity.getType() != null ? entity.getType() : "info")
                .icon(entity.getIcon() != null ? entity.getIcon() : "📅")
                .time(entity.getTime() != null ? entity.getTime() : "Just now")
                .isRead(entity.getIsRead() != null ? entity.getIsRead() : false)
                .userId(entity.getUserId())
                .targetRole(entity.getTargetRole())
                .category(entity.getCategory() != null ? entity.getCategory() : "Notice")
                .createdAt(entity.getCreatedAt())
                .build();
    }

    private String getIconForType(String type) {
        if ("success".equalsIgnoreCase(type)) return "👤";
        if ("warning".equalsIgnoreCase(type)) return "⚠️";
        return "📅";
    }

    private String normalizeRoleName(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String norm = raw.trim().toUpperCase(Locale.ROOT);
        if (norm.startsWith("ROLE_")) {
            norm = norm.substring(5).trim();
        }
        return norm.isEmpty() ? null : norm;
    }

    private List<NotificationDTO> filterNotifications(Long reqUserId, String effectiveRole) {
        String userRoleFinal = normalizeRoleName(effectiveRole);
        List<Notification> all = notificationRepository.findAll();
        List<Notification> filtered = new ArrayList<>();

        for (Notification n : all) {
            if (n.getUserId() != null) {
                if (reqUserId == null || !n.getUserId().equals(reqUserId)) {
                    continue;
                }
            }
            if (n.getTargetRole() != null && !n.getTargetRole().trim().isEmpty()) {
                String target = normalizeRoleName(n.getTargetRole());
                if (target != null && !"ALL".equals(target)
                        && (userRoleFinal == null || !target.equals(userRoleFinal))) {
                    continue;
                }
            }
            filtered.add(n);
        }

        return filtered.stream().map(this::toDTO).collect(Collectors.toList());
    }

    @Override
    @Transactional(readOnly = true)
    public List<NotificationDTO> getAllNotifications() {
        accessService.requireAdmin();
        return notificationRepository.findAll().stream().map(this::toDTO).collect(Collectors.toList());
    }

    @Override
    @Transactional(readOnly = true)
    public List<NotificationDTO> getNotificationsForCurrentUser() {
        String jwtRole = accessService.getCurrentRole();
        Long mySqlUserId = accessService.findCurrentUser().map(User::getId).orElse(null);
        return filterNotifications(mySqlUserId, jwtRole);
    }

    @Override
    @Transactional(readOnly = true)
    public List<NotificationDTO> getNotificationsForUser(Long userId, String role) {
        accessService.requireNotificationUserAccess(userId);

        String effectiveRole;
        if (accessService.isAdmin() && role != null && !role.isBlank()) {
            effectiveRole = role;
        } else if (accessService.isAdmin() && userId != null) {
            Optional<User> uOpt = userRepository.findById(userId);
            effectiveRole = uOpt.map(User::getRole).map(r -> r.getName()).orElse(null);
        } else {
            // Non-admins: never trust client-supplied role query parameter
            effectiveRole = accessService.getCurrentRole();
        }

        return filterNotifications(userId, effectiveRole);
    }

    @Override
    public NotificationDTO createNotification(NotificationDTO dto) {
        accessService.requireAdmin();
        String type = dto.getType() != null ? dto.getType() : "info";
        String icon = dto.getIcon() != null ? dto.getIcon() : getIconForType(type);

        String content = dto.getText() != null && !dto.getText().trim().isEmpty()
                ? dto.getText().trim()
                : (dto.getMessage() != null && !dto.getMessage().trim().isEmpty()
                    ? dto.getMessage().trim()
                    : (dto.getTitle() != null ? dto.getTitle().trim() : "Notification"));

        Notification notification = Notification.builder()
                .title(dto.getTitle() != null ? dto.getTitle() : content)
                .text(content)
                .message(content)
                .type(type)
                .icon(icon)
                .time("Just now")
                .isRead(false)
                .userId(dto.getUserId())
                .targetRole(dto.getTargetRole())
                .category(dto.getCategory() != null ? dto.getCategory() : "Notice")
                .createdAt(LocalDateTime.now())
                .build();

        return toDTO(notificationRepository.save(notification));
    }

    @Override
    public void deleteNotification(Long id) {
        accessService.requireAdmin();
        Notification notification = notificationRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Notification", "id", id));
        notificationRepository.delete(notification);
    }
}
