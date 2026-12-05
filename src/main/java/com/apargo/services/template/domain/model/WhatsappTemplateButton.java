package com.apargo.services.template.domain.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import lombok.ToString;
import java.time.Instant;
import java.util.List;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import com.apargo.services.template.domain.enums.ButtonType;
import com.apargo.services.template.domain.enums.OtpType;

@Entity
@Table(name = "whatsapp_template_buttons", uniqueConstraints = {
        @UniqueConstraint(name = "uk_component_button", columnNames = { "component_id", "button_index" })
})
@Getter
@Setter
@ToString(onlyExplicitlyIncluded = true)
public class WhatsappTemplateButton {

    @ToString.Include
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "component_id", nullable = false)
    private WhatsappTemplateComponent component;

    @Enumerated(EnumType.STRING)
    @Column(name = "button_type", nullable = false)
    private ButtonType buttonType;

    @Column(name = "text", nullable = false, length = 150)
    private String text;

    @Column(name = "url", length = 500)
    private String url;

    @Column(name = "phone_number", length = 30)
    private String phoneNumber;

    @Enumerated(EnumType.STRING)
    @Column(name = "otp_type")
    private OtpType otpType;

    @Column(name = "button_index", nullable = false)
    private Integer buttonIndex;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "example", columnDefinition = "JSON")
    private List<String> example;

    @OneToMany(mappedBy = "button", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<WhatsappTemplateButtonSupportedApp> supportedApps;

    @PrePersist
    protected void onCreate() {
        createdAt = Instant.now();
    }

    /**
     * The label to store for a button. OTP and COPY_CODE buttons may come without one (the
     * validator allows it, and Meta's own GET omits it on a COPY_CODE button) because Meta
     * shows its default. The {@code text} column is NOT NULL, so store that default instead
     * of null; a null made the insert fail with a misleading 409 CONFLICT. Only the stored
     * row gets it: the body sent to Meta is written from the request, unchanged.
     */
    public static String storedText(ButtonType type, OtpType otpType, String text) {
        if (text != null && !text.isBlank()) {
            return text;
        }
        if (type == ButtonType.COPY_CODE) {
            return "Copy offer code";
        }
        if (type == ButtonType.OTP) {
            return otpType == OtpType.COPY_CODE ? "Copy code" : "Autofill";
        }
        return text;
    }
}
