package com.fudly.merchant.shared.security;

import java.util.UUID;

public record CurrentUser(UUID id, boolean admin) {
}
