package com.oriole.platform.identity.api;

import com.oriole.platform.common.api.R;
import com.oriole.platform.identity.api.IdentityModels.UserView;
import com.oriole.platform.identity.api.IdentityModels.InternalAuthorizationResponse;
import com.oriole.platform.common.api.R;
import com.oriole.platform.identity.api.IdentityModels.PermissionCheckRequest;
import com.oriole.platform.identity.api.IdentityModels.PermissionCheckResponse;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;

@FeignClient(name = "platform-identity-service", url = "${identity.service-url:}")
public interface IdentityAuthorizationClient {

    @GetMapping("/api/identity/me")
    R<UserView> currentUser(@RequestHeader("Authorization") String authorization);

    @GetMapping("/api/identity/internal/authorize")
    InternalAuthorizationResponse authorize(@RequestHeader("Authorization") String authorization,
            @RequestParam("permission") String permission);

    @PostMapping("/api/identity/permissions/check")
    R<PermissionCheckResponse> checkPermission(
            @RequestHeader("X-Identity-Internal-Token") String internalToken,
            @RequestBody PermissionCheckRequest request);
}
