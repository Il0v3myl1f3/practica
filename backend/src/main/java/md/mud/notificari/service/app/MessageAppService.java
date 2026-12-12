package md.mud.notificari.service.app;

import static md.mud.notificari.service.app.AppText.blankTo;
import static md.mud.notificari.service.app.AppText.nullToEmpty;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;
import md.mud.notificari.config.ApplicationProperties;
import md.mud.notificari.domain.Message;
import md.mud.notificari.domain.MessageAttachment;
import md.mud.notificari.domain.MessageChannel;
import md.mud.notificari.domain.MessageRecipient;
import md.mud.notificari.domain.MessageTemplate;
import md.mud.notificari.domain.Organization;
import md.mud.notificari.domain.Recipient;
import md.mud.notificari.domain.RecipientChannel;
import md.mud.notificari.domain.enumeration.Channel;
import md.mud.notificari.domain.enumeration.DeliveryStatus;
import md.mud.notificari.domain.enumeration.MessageStatus;
import md.mud.notificari.errors.MessageException;
import md.mud.notificari.repository.MessageAttachmentRepository;
import md.mud.notificari.repository.MessageChannelRepository;
import md.mud.notificari.repository.app.AppMessageRecipientRepository;
import md.mud.notificari.repository.app.AppMessageRepository;
import md.mud.notificari.repository.app.AppMessageTemplateRepository;
import md.mud.notificari.repository.app.AppRecipientGroupRepository;
import md.mud.notificari.repository.app.AppRecipientRepository;
import md.mud.notificari.service.app.AppDtos.AttachmentPayload;
import md.mud.notificari.service.app.AppDtos.ComposePayload;
import md.mud.notificari.service.app.AppDtos.MessageDetail;
import md.mud.notificari.service.app.AppDtos.MessageView;
import md.mud.notificari.service.app.AppDtos.OverviewView;
import md.mud.notificari.service.app.AppDtos.SendPayload;
import md.mud.notificari.service.app.AppDtos.SendResult;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Compunerea, ciornele, trimiterea si istoricul mesajelor, plus panoul de start. */
@Service
@Transactional
public class MessageAppService {

    /** Suma imaginilor unui mesaj, decodate; sub cei 25 MB pe care ii accepta Gmail. */
    private static final long MAX_ATTACHMENTS_BYTES = 20L * 1024 * 1024;

    private final TenantService tenant;
    private final RecipientAppService recipientApp;
    private final AppRecipientRepository recipients;
    private final AppRecipientGroupRepository groups;
    private final AppMessageTemplateRepository templates;
    private final AppMessageRepository messages;
    private final AppMessageRecipientRepository deliveries;
    private final MessageChannelRepository messageChannels;
    private final MessageAttachmentRepository attachments;
    private final ApplicationProperties properties;

    public MessageAppService(
        TenantService tenant,
        RecipientAppService recipientApp,
        AppRecipientRepository recipients,
        AppRecipientGroupRepository groups,
        AppMessageTemplateRepository templates,
        AppMessageRepository messages,
        AppMessageRecipientRepository deliveries,
        MessageChannelRepository messageChannels,
        MessageAttachmentRepository attachments,
        ApplicationProperties properties
    ) {
        this.tenant = tenant;
        this.recipientApp = recipientApp;
        this.recipients = recipients;
        this.groups = groups;
        this.templates = templates;
        this.messages = messages;
        this.deliveries = deliveries;
        this.messageChannels = messageChannels;
        this.attachments = attachments;
        this.properties = properties;
    }

    // ================================================================== reads

    @Transactional(readOnly = true)
    public List<MessageView> sentMessages() {
        Long org = orgId();
        return views(messages.findAllForOrganizationExcept(org, MessageStatus.DRAFT), org);
    }

    @Transactional(readOnly = true)
    public List<MessageView> drafts() {
        Long org = orgId();
        return views(messages.findAllForOrganization(org, MessageStatus.DRAFT), org);
    }

    @Transactional(readOnly = true)
    public MessageDetail message(Long id) {
        Message m = messages.findByIdAndOrganizationId(id, orgId()).orElseThrow(() -> MessageException.notFound(id));
        List<String> names = deliveries
            .findAllForMessage(m.getId())
            .stream()
            .filter(d -> d.getRecipient() != null)
            .map(d -> RecipientAppService.fullName(d.getRecipient()))
            .distinct()
            .sorted()
            .toList();
        List<AttachmentPayload> files = m
            .getAttachmentses()
            .stream()
            .sorted(Comparator.comparing(MessageAttachment::getId))
            // Ca data URL, exact cum le trimite frontendul: <img src> direct, iar decode() il accepta inapoi.
            .map(a ->
                new AttachmentPayload(
                    a.getFileName(),
                    a.getContentType(),
                    "data:" + a.getContentType() + ";base64," + Base64.getEncoder().encodeToString(a.getFile())
                )
            )
            .toList();
        Long templateId = m.getTemplate() == null ? null : m.getTemplate().getId();
        return new MessageDetail(toView(m, files.size()), m.getBodyHtml(), names, templateId, files);
    }

    @Transactional(readOnly = true)
    public OverviewView overview() {
        Long org = orgId();
        return new OverviewView(
            messages.countByOrganizationIdAndStatusNot(org, MessageStatus.DRAFT),
            recipients.countByOrganizationIdAndArchivedAtIsNull(org),
            groups.countByOrganizationId(org),
            messages.countByOrganizationIdAndStatus(org, MessageStatus.DRAFT),
            Math.round(messages.averageRecipientCount(org, MessageStatus.DRAFT)),
            messages.countByOrganizationIdAndStatus(org, MessageStatus.SENT),
            recipientApp.groups()
        );
    }

    // ============================================================ drafts/send

    public MessageView saveDraft(ComposePayload in) {
        Message m = persistMessage(in, MessageStatus.DRAFT, 0);
        return toView(m, m.getAttachmentses().size());
    }

    /** Ciorna se inlocuieste intreaga (canale si imagini incluse), deci primeste un id nou. */
    public MessageView updateDraft(Long id, ComposePayload in) {
        deleteDraft(id);
        return saveDraft(in);
    }

    public void deleteDraft(Long id) {
        Message m = messages
            .findByIdAndOrganizationId(id, orgId())
            .filter(x -> x.getStatus() == MessageStatus.DRAFT)
            .orElseThrow(() -> MessageException.notFound(id));
        messageChannels.deleteAll(m.getChannelses());
        attachments.deleteAll(m.getAttachmentses());
        messages.delete(m);
    }

    /**
     * Pune mesajul in coada: un rand MessageRecipient per (destinatar, canal).
     * Nu face niciun apel de retea, deci tranzactia ramane scurta - trimiterea
     * propriu-zisa e treaba dispecerului.
     *
     * Apelantul e {@link SendCoordinator}, care in modul sincron scurge coada
     * imediat dupa commit.
     */
    public SendResult send(SendPayload payload) {
        if (!properties.getMessaging().isEnabled()) {
            throw MessageException.sendingDisabled();
        }
        Organization org = tenant.currentOrganization();
        ComposePayload compose = payload.message();
        List<Channel> wanted = parseChannels(compose.channels());
        if (wanted.isEmpty()) {
            throw MessageException.noChannelSelected();
        }
        List<Long> ids = payload.recipientIds() == null ? List.of() : payload.recipientIds();
        if (ids.isEmpty()) {
            throw MessageException.noRecipientSelected();
        }
        List<Recipient> targets = recipients.findSendTargets(org.getId(), ids);
        if (targets.isEmpty()) {
            throw MessageException.noRecipientSelected();
        }

        Message message = persistMessage(compose, MessageStatus.QUEUED, targets.size());
        Map<Long, List<String>> overrides = payload.channelOverrides() == null ? Map.of() : payload.channelOverrides();
        Instant now = Instant.now();

        List<MessageRecipient> rows = new ArrayList<>();
        int queued = 0;
        int skipped = 0;

        for (Recipient r : targets) {
            List<Channel> allowed = overrides.containsKey(r.getId()) ? parseChannels(overrides.get(r.getId())) : wanted;
            for (Channel ch : allowed) {
                if (addressFor(r, ch).isEmpty()) {
                    // Canal neconfigurat pentru acest destinatar: nu e o eroare de
                    // livrare, e rezultatul selectiei de la pasul 3. Se noteaza SKIPPED.
                    rows.add(new MessageRecipient().message(message).recipient(r).channel(ch).status(DeliveryStatus.SKIPPED));
                    skipped++;
                    continue;
                }
                rows.add(
                    new MessageRecipient()
                        .message(message)
                        .recipient(r)
                        .channel(ch)
                        .status(DeliveryStatus.PENDING)
                        .attemptCount(0)
                        .nextAttemptAt(now)
                );
                queued++;
            }
        }
        deliveries.saveAll(rows);

        return new SendResult(message.getId(), MessageStatus.QUEUED.name(), queued, 0, 0, skipped, targets.size());
    }

    /** Starea curenta a unei trimiteri - suficient de ieftina pentru poll la cateva secunde. */
    @Transactional(readOnly = true)
    public SendResult sendStatus(Long messageId) {
        Message message = messages.findByIdAndOrganizationId(messageId, orgId()).orElseThrow(() -> MessageException.notFound(messageId));
        Map<DeliveryStatus, Long> counts = deliveries.statusCounts(messageId);
        int queued = count(counts, DeliveryStatus::isInFlight);
        int delivered = count(counts, DeliveryStatus::isSuccess);
        int failed = count(counts, s -> s == DeliveryStatus.FAILED);
        int skipped = count(counts, s -> s == DeliveryStatus.SKIPPED);
        return new SendResult(
            message.getId(),
            message.getStatus().name(),
            queued,
            delivered,
            failed,
            skipped,
            message.getRecipientCount() == null ? 0 : message.getRecipientCount()
        );
    }

    // ================================================================ helpers

    private Message persistMessage(ComposePayload in, MessageStatus status, int recipientCount) {
        List<AttachmentPayload> files = in.attachments() == null ? List.of() : in.attachments();
        List<byte[]> decoded = files.stream().map(a -> decode(a.dataBase64())).toList();
        if (decoded.stream().mapToLong(b -> b.length).sum() > MAX_ATTACHMENTS_BYTES) {
            throw MessageException.attachmentsTooLarge();
        }
        Organization org = tenant.currentOrganization();
        MessageTemplate template = in.templateId() == null
            ? null
            : templates.findByIdAndOrganizationId(in.templateId(), org.getId()).orElse(null);
        Message m = messages.save(
            new Message()
                .subject(blankTo(in.subject(), "Fara subiect"))
                .bodyHtml(nullToEmpty(in.bodyHtml()))
                .status(status)
                .recipientCount(recipientCount)
                .createdAt(Instant.now())
                .organization(org)
                .template(template)
                .createdBy(tenant.currentUser())
        );
        for (Channel ch : parseChannels(in.channels())) {
            m.getChannelses().add(messageChannels.save(new MessageChannel().channel(ch).message(m)));
        }
        for (int i = 0; i < files.size(); i++) {
            AttachmentPayload a = files.get(i);
            m
                .getAttachmentses()
                .add(
                    attachments.save(
                        new MessageAttachment()
                            .fileName(a.fileName())
                            .contentType(a.contentType())
                            .file(decoded.get(i))
                            .fileContentType(a.contentType())
                            .message(m)
                    )
                );
        }
        return m;
    }

    private static Optional<String> addressFor(Recipient r, Channel ch) {
        return r
            .getChannelses()
            .stream()
            .filter(c -> c.getChannel() == ch && Boolean.TRUE.equals(c.getActive()))
            .map(RecipientChannel::getAddress)
            .filter(a -> a != null && !a.isBlank())
            .findFirst();
    }

    private static byte[] decode(String dataUrl) {
        try {
            return Base64.getDecoder().decode(stripDataUrl(dataUrl));
        } catch (IllegalArgumentException e) {
            throw MessageException.invalidAttachment();
        }
    }

    private static String stripDataUrl(String value) {
        if (value == null) {
            return "";
        }
        int comma = value.indexOf(',');
        return value.startsWith("data:") && comma > 0 ? value.substring(comma + 1) : value;
    }

    private Long orgId() {
        return tenant.currentOrganizationId();
    }

    private static List<Channel> parseChannels(List<String> raw) {
        if (raw == null) {
            return List.of();
        }
        return raw
            .stream()
            .filter(s -> s != null && !s.isBlank())
            .map(MessageAppService::parseChannel)
            .distinct()
            .toList();
    }

    private static Channel parseChannel(String raw) {
        String name = raw.trim().toUpperCase(Locale.ROOT);
        return Arrays.stream(Channel.values())
            .filter(c -> c.name().equals(name))
            .findFirst()
            .orElseThrow(() -> MessageException.invalidChannel(raw.trim()));
    }

    private static int count(Map<DeliveryStatus, Long> counts, Predicate<DeliveryStatus> which) {
        return (int) counts.entrySet().stream().filter(e -> which.test(e.getKey())).mapToLong(Map.Entry::getValue).sum();
    }

    /** Numarul de imagini vine dintr-un query agregat: colectia de atasamente ar incarca fisierele. */
    private List<MessageView> views(List<Message> list, Long org) {
        Map<Long, Long> images = new HashMap<>();
        for (Object[] row : messages.attachmentCounts(org)) {
            images.put((Long) row[0], (Long) row[1]);
        }
        return list.stream().map(m -> toView(m, images.getOrDefault(m.getId(), 0L))).toList();
    }

    private static MessageView toView(Message m, long images) {
        List<String> chans = m.getChannelses().stream().map(c -> c.getChannel().name()).sorted().toList();
        return new MessageView(
            m.getId(),
            m.getSubject(),
            chans,
            m.getRecipientCount() == null ? 0 : m.getRecipientCount(),
            m.getCreatedAt(),
            m.getSentAt(),
            m.getStatus().name(),
            (int) images
        );
    }
}
