package com.microclinicplus.api.auth;

import jakarta.validation.Valid;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class UserProvisioningController {

    private final UserProvisioningService provisioning;

    public UserProvisioningController(UserProvisioningService provisioning) {
        this.provisioning = provisioning;
    }

    @PostMapping("/api/v1/bootstrap/admin")
    ResponseEntity<ProvisionedUserResponse> bootstrapAdmin(
            @RequestHeader(name = "X-Bootstrap-Token", required = false) String bootstrapToken,
            @Valid @RequestBody BootstrapAdminRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(provisioning.bootstrapAdmin(request, bootstrapToken));
    }

    @PostMapping("/api/v1/admin/users")
    ResponseEntity<ProvisionedUserResponse> provisionUser(@Valid @RequestBody ProvisionUserRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(provisioning.provisionUser(request));
    }
}
