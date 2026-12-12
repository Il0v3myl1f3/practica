package md.mud.notificari.service.app;

import static md.mud.notificari.service.app.AppText.blankTo;
import static md.mud.notificari.service.app.AppText.nullToEmpty;

import jakarta.validation.Validator;
import java.util.ArrayList;
import java.util.List;
import md.mud.notificari.domain.MessageTemplate;
import md.mud.notificari.errors.MessageTemplateException;
import md.mud.notificari.repository.app.AppMessageTemplateRepository;
import md.mud.notificari.service.app.AppDtos.TemplateView;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Ecranul Sabloane. */
@Service
@Transactional
public class TemplateAppService {

    private static final Logger LOG = LoggerFactory.getLogger(TemplateAppService.class);
    private static final String DEFAULT_DESCRIPTION = "Sablon creat de tine.";

    private final TenantService tenant;
    private final AppMessageTemplateRepository templates;
    private final Validator validator;

    public TemplateAppService(TenantService tenant, AppMessageTemplateRepository templates, Validator validator) {
        this.tenant = tenant;
        this.templates = templates;
        this.validator = validator;
    }

    @Transactional(readOnly = true)
    public List<TemplateView> templates() {
        return templates.findByOrganizationIdOrderByNameAsc(orgId()).stream().map(TemplateAppService::toView).toList();
    }

    public TemplateView createTemplate(TemplateView in) {
        String name = in.name().trim();
        if (templates.existsByOrganizationIdAndNameIgnoreCase(orgId(), name)) {
            throw MessageTemplateException.nameAlreadyUsed();
        }
        MessageTemplate t = templates.save(
            new MessageTemplate()
                .name(name)
                .description(blankTo(in.description(), DEFAULT_DESCRIPTION))
                .subject(blankTo(in.subject(), name))
                .body(nullToEmpty(in.body()))
                .organization(tenant.currentOrganization())
        );
        return toView(t);
    }

    public TemplateView updateTemplate(Long id, TemplateView in) {
        MessageTemplate t = templates.findByIdAndOrganizationId(id, orgId()).orElseThrow(() -> MessageTemplateException.notFound(id));
        String name = in.name().trim();
        if (templates.existsByOrganizationIdAndNameIgnoreCaseAndIdNot(orgId(), name, id)) {
            throw MessageTemplateException.nameAlreadyUsed();
        }
        t.name(name)
            .description(blankTo(in.description(), DEFAULT_DESCRIPTION))
            .subject(blankTo(in.subject(), name))
            .body(nullToEmpty(in.body()));
        templates.save(t);
        return toView(t);
    }

    public void deleteTemplate(Long id) {
        templates.delete(templates.findByIdAndOrganizationId(id, orgId()).orElseThrow(() -> MessageTemplateException.notFound(id)));
    }

    public List<TemplateView> importTemplates(List<TemplateView> rows) {
        List<TemplateView> added = new ArrayList<>();
        for (TemplateView row : rows) {
            if (!validator.validate(row).isEmpty()) {
                LOG.debug("Sablon invalid sarit la import: {}", row.name());
                continue;
            }
            try {
                added.add(createTemplate(row));
            } catch (MessageTemplateException e) {
                LOG.debug("Sablon sarit la import: {}", e.getMessage());
            }
        }
        return added;
    }

    private Long orgId() {
        return tenant.currentOrganizationId();
    }

    private static TemplateView toView(MessageTemplate t) {
        return new TemplateView(t.getId(), t.getName(), t.getDescription(), t.getSubject(), t.getBody());
    }
}
