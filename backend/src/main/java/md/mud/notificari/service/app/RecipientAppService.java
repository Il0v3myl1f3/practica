package md.mud.notificari.service.app;

import static md.mud.notificari.service.app.AppText.nullToEmpty;
import static md.mud.notificari.service.app.AppText.required;

import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import md.mud.notificari.domain.Organization;
import md.mud.notificari.domain.Recipient;
import md.mud.notificari.domain.RecipientChannel;
import md.mud.notificari.domain.RecipientGroup;
import md.mud.notificari.domain.enumeration.Channel;
import md.mud.notificari.errors.GroupException;
import md.mud.notificari.errors.RecipientException;
import md.mud.notificari.repository.app.AppMessageRecipientRepository;
import md.mud.notificari.repository.app.AppRecipientChannelRepository;
import md.mud.notificari.repository.app.AppRecipientGroupRepository;
import md.mud.notificari.repository.app.AppRecipientRepository;
import md.mud.notificari.service.app.AppDtos.GroupUpsert;
import md.mud.notificari.service.app.AppDtos.GroupView;
import md.mud.notificari.service.app.AppDtos.RecipientUpsert;
import md.mud.notificari.service.app.AppDtos.RecipientView;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Ecranul Destinatari: oamenii, grupurile lor si adresele de pe fiecare canal. */
@Service
@Transactional
public class RecipientAppService {

    private static final Logger LOG = LoggerFactory.getLogger(RecipientAppService.class);

    private final TenantService tenant;
    private final AppRecipientRepository recipients;
    private final AppRecipientGroupRepository groups;
    private final AppRecipientChannelRepository recipientChannels;
    private final AppMessageRecipientRepository deliveries;

    public RecipientAppService(
        TenantService tenant,
        AppRecipientRepository recipients,
        AppRecipientGroupRepository groups,
        AppRecipientChannelRepository recipientChannels,
        AppMessageRecipientRepository deliveries
    ) {
        this.tenant = tenant;
        this.recipients = recipients;
        this.groups = groups;
        this.recipientChannels = recipientChannels;
        this.deliveries = deliveries;
    }

    // ============================================================= recipients

    @Transactional(readOnly = true)
    public List<RecipientView> recipients() {
        return recipients.findAllForOrganization(orgId()).stream().map(RecipientAppService::toView).toList();
    }

    public RecipientView createRecipient(RecipientUpsert in) {
        Organization org = tenant.currentOrganization();
        String email = required(in.email(), "Emailul");
        recipients
            .findByOrganizationIdAndEmailIgnoreCaseAndArchivedAtIsNull(org.getId(), email)
            .ifPresent(r -> {
                throw RecipientException.emailAlreadyUsed();
            });
        Recipient saved = recipients.save(
            new Recipient()
                .firstName(required(in.firstName(), "Prenumele"))
                .lastName(required(in.lastName(), "Numele"))
                .email(email)
                .createdAt(Instant.now())
                .organization(org)
                .recipientGroup(resolveGroup(org, in.group()))
        );
        syncChannels(saved, in);
        return toView(recipients.findByIdAndOrganizationId(saved.getId(), org.getId()).orElseThrow());
    }

    public RecipientView updateRecipient(Long id, RecipientUpsert in) {
        Organization org = tenant.currentOrganization();
        Recipient r = recipients.findByIdAndOrganizationId(id, org.getId()).orElseThrow(() -> RecipientException.notFound(id));
        String email = required(in.email(), "Emailul");
        recipients
            .findByOrganizationIdAndEmailIgnoreCaseAndArchivedAtIsNull(org.getId(), email)
            .filter(other -> !other.getId().equals(id))
            .ifPresent(other -> {
                throw RecipientException.emailAlreadyUsed();
            });
        r
            .firstName(required(in.firstName(), "Prenumele"))
            .lastName(required(in.lastName(), "Numele"))
            .email(email)
            .recipientGroup(resolveGroup(org, in.group()));
        recipients.save(r);
        syncChannels(r, in);
        return toView(recipients.findByIdAndOrganizationId(id, org.getId()).orElseThrow());
    }

    /**
     * Sterge destinatarul daca nu a primit nimic; altfel il arhiveaza, fiindca
     * istoricul livrarilor trimite catre randul lui cu FK obligatoriu. In ambele
     * cazuri dispare din toate ecranele.
     */
    public void deleteRecipient(Long id) {
        Recipient r = recipients.findByIdAndOrganizationId(id, orgId()).orElseThrow(() -> RecipientException.notFound(id));
        if (deliveries.existsByRecipientId(r.getId())) {
            recipients.save(r.archivedAt(Instant.now()));
            return;
        }
        recipientChannels.deleteByRecipientId(r.getId());
        recipients.delete(r);
    }

    /**
     * Bulk import: a row whose email already exists is skipped, not rejected.
     *
     * Un chat Telegram deja legat la altcineva nu costa insa toata linia: omul
     * intra fara Telegram. Frontendul goleste celula inainte de a trimite, deci
     * aici ajung doar cursele (doi utilizatori care importa in acelasi timp).
     */
    public List<RecipientView> importRecipients(List<RecipientUpsert> rows) {
        List<RecipientView> added = new ArrayList<>();
        for (RecipientUpsert row : rows) {
            try {
                added.add(createRecipient(freeTakenAddresses(row)));
            } catch (IllegalArgumentException | RecipientException e) {
                LOG.debug("Linie sarita la import: {}", e.getMessage());
            }
        }
        return added;
    }

    /** Adresele deja luate se sterg din linie inainte de a crea ceva, ca sa nu ramana un destinatar pe jumatate scris. */
    private RecipientUpsert freeTakenAddresses(RecipientUpsert row) {
        return new RecipientUpsert(
            row.firstName(),
            row.lastName(),
            row.email(),
            row.group(),
            freeAddress(Channel.TELEGRAM, row.telegramChatId()),
            freeAddress(Channel.DISCORD, row.discordUserId())
        );
    }

    private String freeAddress(Channel channel, String address) {
        String trimmed = address == null ? "" : address.trim();
        return trimmed.isEmpty() || addressOwner(channel, trimmed, null).isEmpty() ? address : null;
    }

    // ================================================================= groups

    @Transactional(readOnly = true)
    public List<GroupView> groups() {
        Long org = orgId();
        Map<Long, Long> counts = recipients
            .findAllForOrganization(org)
            .stream()
            .filter(r -> r.getRecipientGroup() != null)
            .collect(Collectors.groupingBy(r -> r.getRecipientGroup().getId(), Collectors.counting()));
        return groups
            .findByOrganizationIdOrderByNameAsc(org)
            .stream()
            .map(g -> new GroupView(g.getId(), g.getName(), counts.getOrDefault(g.getId(), 0L)))
            .toList();
    }

    public GroupView createGroup(GroupUpsert in) {
        Organization org = tenant.currentOrganization();
        String name = required(in.name(), "Numele grupului");
        if (groups.findByOrganizationIdAndNameIgnoreCase(org.getId(), name).isPresent()) {
            throw GroupException.nameAlreadyUsed();
        }
        RecipientGroup g = groups.save(new RecipientGroup().name(name).organization(org));
        return new GroupView(g.getId(), g.getName(), 0);
    }

    public GroupView updateGroup(Long id, GroupUpsert in) {
        Long org = orgId();
        RecipientGroup g = groups.findByIdAndOrganizationId(id, org).orElseThrow(() -> GroupException.notFound(id));
        String name = required(in.name(), "Numele grupului");
        groups
            .findByOrganizationIdAndNameIgnoreCase(org, name)
            .filter(other -> !other.getId().equals(id))
            .ifPresent(other -> {
                throw GroupException.nameAlreadyUsed();
            });
        g.name(name);
        groups.save(g);
        return new GroupView(g.getId(), g.getName(), recipients.countByRecipientGroupId(id));
    }

    /**
     * FK-ul de pe Recipient e obligatoriu (optional = false): un grup cu destinatari nu poate
     * fi sters fara sa-i strice pe cei ramasi fara grup. Numaram si arhivatii, nu doar cei vii -
     * tot tin FK-ul spre grup.
     */
    public void deleteGroup(Long id) {
        RecipientGroup g = groups.findByIdAndOrganizationId(id, orgId()).orElseThrow(() -> GroupException.notFound(id));
        long count = recipients.countByRecipientGroupId(id);
        if (count > 0) {
            throw GroupException.hasRecipients(count);
        }
        groups.delete(g);
    }

    // ============================================== legarea din ecranele de conectare

    /**
     * Leaga o adresa venita de la bot (chat Telegram, user Discord) la un destinatar.
     * {@code verified = true}: adresa nu e scrisa de mana, vine din ce a vazut botul.
     */
    public void linkAddress(Channel channel, String address, Long recipientId) {
        Recipient recipient = recipients
            .findByIdAndOrganizationId(recipientId, orgId())
            .orElseThrow(() -> RecipientException.notFound(recipientId));
        addressOwner(channel, address, recipient.getId()).ifPresent(other -> {
            throw alreadyLinked(channel, other);
        });
        RecipientChannel row = recipientChannels
            .findByRecipientId(recipient.getId())
            .stream()
            .filter(c -> c.getChannel() == channel)
            .findFirst()
            .orElseGet(() -> new RecipientChannel().channel(channel).recipient(recipient));
        recipientChannels.save(row.address(address).active(true).verified(true));
        LOG.debug("Adresa {} pe {} legata la destinatarul {}", address, channel, recipient.getId());
    }

    /** Adresele deja legate pe un canal, dupa adresa - ca ecranul de conectare sa arate la cine e legat fiecare contact. */
    @Transactional(readOnly = true)
    public Map<String, RecipientChannel> linkedAddresses(Channel channel) {
        Map<String, RecipientChannel> byAddress = new HashMap<>();
        for (RecipientChannel row : recipientChannels.findAllForOrganizationAndChannel(orgId(), channel)) {
            if (row.getAddress() != null && !row.getAddress().isBlank()) {
                byAddress.put(row.getAddress().trim(), row);
            }
        }
        return byAddress;
    }

    public static String fullName(Recipient r) {
        String name = (nullToEmpty(r.getFirstName()) + " " + nullToEmpty(r.getLastName())).trim();
        return name.isEmpty() ? r.getEmail() : name;
    }

    // ================================================================ helpers

    private void syncChannels(Recipient r, RecipientUpsert in) {
        // Randurile se rescriu din formular, dar "verified" nu se pierde daca adresa
        // a ramas aceeasi: un chat Telegram legat din ecranul de conectare e verificat,
        // iar o simpla editare de nume nu are de ce sa-l retrogradeze.
        Map<Channel, RecipientChannel> before = r.getId() == null
            ? Map.of()
            : recipientChannels
                .findByRecipientId(r.getId())
                .stream()
                .collect(Collectors.toMap(RecipientChannel::getChannel, c -> c, (a, b) -> a, () -> new EnumMap<>(Channel.class)));
        recipientChannels.deleteByRecipientId(r.getId());
        recipientChannels.save(
            new RecipientChannel().channel(Channel.EMAIL).address(r.getEmail()).active(true).verified(true).recipient(r)
        );
        saveAddress(r, Channel.TELEGRAM, in.telegramChatId(), before);
        saveAddress(r, Channel.DISCORD, in.discordUserId(), before);
    }

    private void saveAddress(Recipient r, Channel channel, String raw, Map<Channel, RecipientChannel> before) {
        if (raw == null || raw.isBlank()) {
            return;
        }
        String address = raw.trim();
        addressOwner(channel, address, r.getId()).ifPresent(other -> {
            throw alreadyLinked(channel, other);
        });
        recipientChannels.save(
            new RecipientChannel()
                .channel(channel)
                .address(address)
                .active(true)
                .verified(wasVerified(before.get(channel), address))
                .recipient(r)
        );
    }

    /**
     * Destinatarul care are deja aceasta adresa pe acest canal, daca e altul decat
     * {@code selfId} ({@code null} inseamna "oricine conteaza").
     *
     * Aceeasi adresa nu poate fi a doua persoane: mesajul ar ajunge de doua ori
     * la una si deloc la cealalta.
     *
     * ponytail: regula e doar in Java; doua legari simultane ale aceleiasi adrese pot trece
     * amandoua. Un index unic ar avea nevoie de organization_id pe recipient_channel.
     */
    private Optional<Recipient> addressOwner(Channel channel, String address, Long selfId) {
        return recipientChannels
            .findAllForOrganizationAndChannel(orgId(), channel)
            .stream()
            .filter(c -> address.equals(c.getAddress() == null ? null : c.getAddress().trim()))
            .map(RecipientChannel::getRecipient)
            .filter(other -> !other.getId().equals(selfId))
            .findFirst();
    }

    private static RecipientException alreadyLinked(Channel channel, Recipient owner) {
        return channel == Channel.DISCORD
            ? RecipientException.discordIdAlreadyLinked(fullName(owner))
            : RecipientException.chatIdAlreadyLinked(fullName(owner));
    }

    private static boolean wasVerified(RecipientChannel previous, String address) {
        return previous != null && Boolean.TRUE.equals(previous.getVerified()) && address.equals(previous.getAddress());
    }

    private RecipientGroup resolveGroup(Organization org, String name) {
        String clean = required(name, "Grupul");
        return groups
            .findByOrganizationIdAndNameIgnoreCase(org.getId(), clean)
            .orElseGet(() -> groups.save(new RecipientGroup().name(clean).organization(org)));
    }

    private Long orgId() {
        return tenant.currentOrganizationId();
    }

    private static RecipientView toView(Recipient r) {
        List<String> chans = r
            .getChannelses()
            .stream()
            .filter(c -> Boolean.TRUE.equals(c.getActive()))
            .map(c -> c.getChannel().name())
            .sorted()
            .toList();
        return new RecipientView(
            r.getId(),
            r.getFirstName(),
            r.getLastName(),
            fullName(r),
            r.getEmail(),
            r.getRecipientGroup() == null ? null : r.getRecipientGroup().getName(),
            addressOf(r, Channel.TELEGRAM),
            chans,
            addressOf(r, Channel.DISCORD)
        );
    }

    private static String addressOf(Recipient r, Channel ch) {
        return r
            .getChannelses()
            .stream()
            .filter(c -> c.getChannel() == ch && Boolean.TRUE.equals(c.getActive()))
            .map(RecipientChannel::getAddress)
            .findFirst()
            .orElse(null);
    }
}
