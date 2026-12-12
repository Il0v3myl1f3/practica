package md.mud.notificari.service.app;

import java.time.Instant;
import java.util.Locale;
import md.mud.notificari.domain.Membership;
import md.mud.notificari.domain.Organization;
import md.mud.notificari.domain.User;
import md.mud.notificari.domain.enumeration.MemberRole;
import md.mud.notificari.repository.MembershipRepository;
import md.mud.notificari.repository.OrganizationRepository;
import md.mud.notificari.repository.UserRepository;
import md.mud.notificari.repository.app.AppMembershipRepository;
import md.mud.notificari.security.SecurityUtils;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

/**
 * Resolves the organization the current user works in.
 *
 * Multi-tenancy is invisible in the UI: every user belongs to exactly one
 * organization, created on first use. All app queries are scoped through here.
 */
@Service
public class TenantService {

    private static final String ORG_ID_ATTRIBUTE = TenantService.class.getName() + ".orgId";

    private final UserRepository userRepository;
    private final MembershipRepository membershipRepository;
    private final AppMembershipRepository appMembershipRepository;
    private final OrganizationRepository organizationRepository;
    private final TransactionTemplate requiresNew;

    public TenantService(
        UserRepository userRepository,
        MembershipRepository membershipRepository,
        AppMembershipRepository appMembershipRepository,
        OrganizationRepository organizationRepository,
        PlatformTransactionManager transactionManager
    ) {
        this.userRepository = userRepository;
        this.membershipRepository = membershipRepository;
        this.appMembershipRepository = appMembershipRepository;
        this.organizationRepository = organizationRepository;
        this.requiresNew = new TransactionTemplate(transactionManager);
        this.requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public User currentUser() {
        return userRepository.findOneByLogin(currentLogin()).orElseThrow(TenantService::unknownUser);
    }

    /**
     * Id-ul organizatiei userului logat. Se calculeaza o singura data pe request:
     * un ecran cere organizatia de mai multe ori, iar fiecare cerere costa un query.
     */
    public Long currentOrganizationId() {
        RequestAttributes request = RequestContextHolder.getRequestAttributes();
        if (request != null && request.getAttribute(ORG_ID_ATTRIBUTE, RequestAttributes.SCOPE_REQUEST) instanceof Long cached) {
            return cached;
        }
        String login = currentLogin();
        Long orgId = appMembershipRepository.findOrganizationIdByLogin(login).orElseGet(() -> createDefaultFor(login));
        if (request != null) {
            request.setAttribute(ORG_ID_ATTRIBUTE, orgId, RequestAttributes.SCOPE_REQUEST);
        }
        return orgId;
    }

    /** Referinta (fara query) catre organizatia curenta, pentru relatiile entitatilor noi. */
    public Organization currentOrganization() {
        return organizationRepository.getReferenceById(currentOrganizationId());
    }

    /**
     * Organizatia implicita se creeaza in tranzactia ei: apelantul poate fi o citire
     * ({@code readOnly}), in care un INSERT nu s-ar salva. Daca alt request al
     * aceluiasi user a creat-o intre timp, {@code ux_membership__user_id} refuza al
     * doilea rand si o citim pe a lui.
     */
    private Long createDefaultFor(String login) {
        try {
            return requiresNew.execute(status -> {
                User user = userRepository.findOneByLogin(login).orElseThrow(TenantService::unknownUser);
                Organization org = organizationRepository.save(
                    new Organization()
                        .name("Organizația " + login)
                        .slug(slugify(login) + "-" + System.currentTimeMillis())
                        .createdAt(Instant.now())
                );
                membershipRepository.save(new Membership().user(user).organization(org).role(MemberRole.OWNER));
                return org.getId();
            });
        } catch (DataIntegrityViolationException e) {
            return appMembershipRepository.findOrganizationIdByLogin(login).orElseThrow(() -> e);
        }
    }

    private static String currentLogin() {
        return SecurityUtils.getCurrentUserLogin().orElseThrow(TenantService::unknownUser);
    }

    private static IllegalStateException unknownUser() {
        return new IllegalStateException("Utilizatorul curent nu a putut fi identificat.");
    }

    private static String slugify(String value) {
        String slug = value.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("(^-|-$)", "");
        return slug.isEmpty() ? "org" : slug;
    }
}
