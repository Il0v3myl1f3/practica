package md.mud.notificari.service.app;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/** Payloads for the app-facing API. Kept together: they are plain data, not domain. */
public final class AppDtos {

    private AppDtos() {}

    // ---------------------------------------------------------------- views

    public record RecipientView(
        Long id,
        String firstName,
        String lastName,
        String name,
        String email,
        String group,
        String telegramChatId,
        List<String> channels,
        String discordUserId
    ) {}

    public record GroupView(Long id, String name, long count) {}

    /** Si cerere: create/update/import de sabloane trimit aceeasi forma. Limitele sunt ale coloanelor. */
    public record TemplateView(
        Long id,
        @NotBlank(message = "Numele sablonului este obligatoriu.")
        @Size(max = 120, message = "Numele sablonului are cel mult 120 de caractere.")
        String name,
        @Size(max = 500, message = "Descrierea are cel mult 500 de caractere.") String description,
        @Size(max = 200, message = "Subiectul are cel mult 200 de caractere.") String subject,
        String body
    ) {}

    public record MessageView(
        Long id,
        String subject,
        List<String> channels,
        int recipientCount,
        Instant createdAt,
        Instant sentAt,
        String status,
        int images
    ) {}

    /** {@code templateId} si {@code attachments} permit reluarea unei ciorne sau retrimiterea fara sa se piarda imaginile. */
    public record MessageDetail(
        MessageView summary,
        String bodyHtml,
        List<String> recipientNames,
        Long templateId,
        List<AttachmentPayload> attachments
    ) {}

    public record OverviewView(
        long totalSent,
        long recipients,
        long groups,
        long drafts,
        long averageReach,
        long fullyDelivered,
        List<GroupView> groupDistribution
    ) {}

    /**
     * Starea unei trimiteri. Cat timp {@code status} e QUEUED, {@code queued} e
     * numarul de livrari inca in lucru si restul cresc pe masura ce coada se
     * scurge; frontendul reinterogheaza pana cand statusul nu mai e QUEUED.
     */
    public record SendResult(
        Long messageId,
        String status,
        int queued,
        int delivered,
        int failed,
        int skipped,
        int recipientCount
    ) {}

    /**
     * Contactele botului de Telegram, adica oamenii care i-au scris. Un bot nu
     * poate scrie primul nimanui, deci asta e singura cale de a afla un chat ID.
     *
     * {@code botUsername} e pentru linkul t.me/... pe care il dai oamenilor;
     * {@code recipientId} e nenul cand chat ID-ul e deja legat la un destinatar.
     */
    public record TelegramDirectory(String botUsername, List<TelegramContact> contacts) {}

    public record TelegramContact(
        String chatId,
        String name,
        String username,
        String lastMessage,
        Instant lastAt,
        Long recipientId,
        String recipientName
    ) {}

    // ------------------------------------------------------------- requests

    /** Limitele sunt ale coloanelor din recipient, recipient_group si recipient_channel. */
    public record RecipientUpsert(
        @NotBlank(message = "Prenumele este obligatoriu.")
        @Size(max = 60, message = "Prenumele are cel mult 60 de caractere.")
        String firstName,
        @NotBlank(message = "Numele este obligatoriu.") @Size(max = 60, message = "Numele are cel mult 60 de caractere.") String lastName,
        @NotBlank(message = "Emailul este obligatoriu.")
        @Size(max = 254, message = "Emailul are cel mult 254 de caractere.")
        @Pattern(regexp = "^\\s*[^\\s@]+@[^\\s@]+\\.[^\\s@]+\\s*$", message = "Emailul nu este valid.")
        String email,
        @NotBlank(message = "Grupul este obligatoriu.")
        @Size(max = 80, message = "Numele grupului are cel mult 80 de caractere.")
        String group,
        @Size(max = 254, message = "Adresa are cel mult 254 de caractere.") String telegramChatId,
        @Size(max = 254, message = "Adresa are cel mult 254 de caractere.") String discordUserId
    ) {}

    public record GroupUpsert(
        @NotBlank(message = "Numele grupului este obligatoriu.")
        @Size(max = 80, message = "Numele grupului are cel mult 80 de caractere.")
        String name
    ) {}

    /** {@code dataBase64} e un data URL; 7.000.000 de caractere inseamna ~5 MB decodat. */
    public record AttachmentPayload(
        @NotBlank(message = "Imaginea nu are nume.") @Size(max = 255, message = "Numele imaginii are cel mult 255 de caractere.") String fileName,
        @Pattern(regexp = "image/.+", message = "Se pot atasa doar imagini.") String contentType,
        @NotBlank(message = "Imaginea e goala.") @Size(max = 7_000_000, message = "O imagine poate avea cel mult 5 MB.") String dataBase64
    ) {}

    public record ComposePayload(
        @Size(max = 200, message = "Subiectul are cel mult 200 de caractere.") String subject,
        String bodyHtml,
        List<String> channels,
        Long templateId,
        @Size(max = 10, message = "Poti atasa cel mult 10 imagini.") List<@Valid AttachmentPayload> attachments
    ) {}

    /**
     * channelOverrides maps a recipient id to the subset of channels the message
     * should actually go out on — the per-person resolution of a channel conflict.
     */
    public record SendPayload(
        @NotNull(message = "Mesajul lipseste.") @Valid ComposePayload message,
        List<Long> recipientIds,
        Map<Long, List<String>> channelOverrides
    ) {}

    public record TelegramLink(String chatId, Long recipientId) {}

    /**
     * Membrii serverului Discord, pentru ecranul de conectare. {@code inviteUrl} e
     * linkul de invitare al botului, construit din id-ul lui; {@code recipientId} e
     * nenul cand user id-ul e deja legat la un destinatar.
     */
    public record DiscordDirectory(String guildName, String inviteUrl, List<DiscordMember> members) {}

    public record DiscordMember(String userId, String name, String username, Long recipientId, String recipientName) {}

    public record DiscordLink(String userId, Long recipientId) {}
}
