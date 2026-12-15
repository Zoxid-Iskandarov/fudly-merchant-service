package com.fudly.merchant.branch.domain.model;

import com.fudly.merchant.merchant.domain.model.Merchant;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.UUID;

@Entity
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class Branch {
    public static final String DEFAULT_TIMEZONE = "Asia/Tashkent";

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false)
    private String address;

    @Column(nullable = false)
    private double latitude;

    @Column(nullable = false)
    private double longitude;

    @Column(nullable = false, length = 50)
    private String timezone = DEFAULT_TIMEZONE;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "opening_hours", columnDefinition = "jsonb")
    private List<OpeningHours> openingHours;

    @Column(name = "open24x7", nullable = false)
    private boolean open24x7;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 50)
    private BranchStatus status;

    @Version
    private Long version;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "merchant_id", nullable = false)
    private Merchant merchant;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public Boolean openAt(ZonedDateTime now) {
        if (status != BranchStatus.OPEN) {
            return false;
        }

        if (open24x7) {
            return true;
        }

        if (openingHours == null || openingHours.isEmpty()) {
            return null;
        }

        int minuteOfWeek = (now.getDayOfWeek().getValue() - 1) * OpeningHours.MINUTES_PER_DAY
                + now.getHour() * 60
                + now.getMinute();

        return openingHours.stream()
                .anyMatch(hours -> hours.covers(minuteOfWeek));
    }

    public Boolean openAt(Instant instant) {
        return openAt(instant.atZone(ZoneId.of(timezone)));
    }
}
