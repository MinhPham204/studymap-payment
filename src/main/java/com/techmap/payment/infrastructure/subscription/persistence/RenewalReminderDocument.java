package com.techmap.payment.infrastructure.subscription.persistence;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Version;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;

import java.time.Instant;

@Document(collection = "tbl_renewal_reminders")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@CompoundIndex(name = "user_expired_period_unique_idx", def = "{'user_id': 1, 'expired_period_end': 1}", unique = true)
public class RenewalReminderDocument {
    @Id
    private String id;

    @Field("user_id")
    private String userId;

    @Field("expired_period_end")
    private Instant expiredPeriodEnd;

    @Field("event_id")
    private String eventId;

    @Field("status")
    private RenewalReminderStatus status;

    @Field("snoozed_until")
    private Instant snoozedUntil;

    @Field("email_status")
    private String emailStatus;

    @Field("notification_status")
    private String notificationStatus;

    @Version
    @Field("version")
    private Long version;

    @CreatedDate
    @Field("created_at")
    private Instant createdAt;
}
