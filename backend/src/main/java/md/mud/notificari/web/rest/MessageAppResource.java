package md.mud.notificari.web.rest;

import jakarta.validation.Valid;
import java.util.List;
import md.mud.notificari.service.app.AppDtos.ComposePayload;
import md.mud.notificari.service.app.AppDtos.MessageDetail;
import md.mud.notificari.service.app.AppDtos.MessageView;
import md.mud.notificari.service.app.AppDtos.OverviewView;
import md.mud.notificari.service.app.AppDtos.SendPayload;
import md.mud.notificari.service.app.AppDtos.SendResult;
import md.mud.notificari.service.app.MessageAppService;
import md.mud.notificari.service.app.SendCoordinator;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Panoul de start, compunerea si trimiterea, ciornele si istoricul. */
@RestController
@RequestMapping("/api/app")
public class MessageAppResource {

    private final MessageAppService app;
    private final SendCoordinator sending;

    public MessageAppResource(MessageAppService app, SendCoordinator sending) {
        this.app = app;
        this.sending = sending;
    }

    @GetMapping("/overview")
    public OverviewView overview() {
        return app.overview();
    }

    @GetMapping("/messages")
    public List<MessageView> sent() {
        return app.sentMessages();
    }

    @GetMapping("/messages/{id}")
    public MessageDetail message(@PathVariable Long id) {
        return app.message(id);
    }

    @PostMapping("/messages/send")
    public SendResult send(@Valid @RequestBody SendPayload body) {
        return sending.send(body);
    }

    /** Starea trimiterii, pentru ecranul de compunere cat timp mesajul e in coada. */
    @GetMapping("/messages/{id}/status")
    public SendResult sendStatus(@PathVariable Long id) {
        return app.sendStatus(id);
    }

    @GetMapping("/drafts")
    public List<MessageView> drafts() {
        return app.drafts();
    }

    @PostMapping("/drafts")
    public MessageView saveDraft(@Valid @RequestBody ComposePayload body) {
        return app.saveDraft(body);
    }

    @PutMapping("/drafts/{id}")
    public MessageView updateDraft(@PathVariable Long id, @Valid @RequestBody ComposePayload body) {
        return app.updateDraft(id, body);
    }

    @DeleteMapping("/drafts/{id}")
    public ResponseEntity<Void> deleteDraft(@PathVariable Long id) {
        app.deleteDraft(id);
        return ResponseEntity.noContent().build();
    }
}
