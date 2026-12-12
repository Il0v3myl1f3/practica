package md.mud.notificari.web.rest;

import java.util.List;
import java.util.Map;
import md.mud.notificari.service.app.AppDtos.DiscordDirectory;
import md.mud.notificari.service.app.AppDtos.DiscordLink;
import md.mud.notificari.service.app.AppDtos.GroupUpsert;
import md.mud.notificari.service.app.AppDtos.GroupView;
import md.mud.notificari.service.app.AppDtos.RecipientUpsert;
import md.mud.notificari.service.app.AppDtos.RecipientView;
import md.mud.notificari.service.app.AppDtos.TelegramDirectory;
import md.mud.notificari.service.app.AppDtos.TelegramLink;
import md.mud.notificari.service.app.DiscordLinkService;
import md.mud.notificari.service.app.RecipientAppService;
import md.mud.notificari.service.app.TelegramLinkService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Ecranul Destinatari: oameni, grupuri si legarea lor la Telegram/Discord. Totul in organizatia userului logat. */
@RestController
@RequestMapping("/api/app")
public class RecipientAppResource {

    private final RecipientAppService app;
    private final TelegramLinkService telegram;
    private final DiscordLinkService discord;

    public RecipientAppResource(RecipientAppService app, TelegramLinkService telegram, DiscordLinkService discord) {
        this.app = app;
        this.telegram = telegram;
        this.discord = discord;
    }

    @GetMapping("/recipients")
    public List<RecipientView> recipients() {
        return app.recipients();
    }

    @PostMapping("/recipients")
    public RecipientView createRecipient(@RequestBody RecipientUpsert body) {
        return app.createRecipient(body);
    }

    @PutMapping("/recipients/{id}")
    public RecipientView updateRecipient(@PathVariable Long id, @RequestBody RecipientUpsert body) {
        return app.updateRecipient(id, body);
    }

    @DeleteMapping("/recipients/{id}")
    public ResponseEntity<Void> deleteRecipient(@PathVariable Long id) {
        app.deleteRecipient(id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/recipients/bulk")
    public List<RecipientView> importRecipients(@RequestBody List<RecipientUpsert> body) {
        return app.importRecipients(body);
    }

    @GetMapping("/groups")
    public List<GroupView> groups() {
        return app.groups();
    }

    @PostMapping("/groups")
    public GroupView createGroup(@RequestBody GroupUpsert body) {
        return app.createGroup(body);
    }

    @PutMapping("/groups/{id}")
    public GroupView updateGroup(@PathVariable Long id, @RequestBody GroupUpsert body) {
        return app.updateGroup(id, body);
    }

    @DeleteMapping("/groups/{id}")
    public ResponseEntity<Void> deleteGroup(@PathVariable Long id) {
        app.deleteGroup(id);
        return ResponseEntity.noContent().build();
    }

    /** Oamenii care au scris botului, cu chat ID-ul lor - de aici se leaga destinatarii. */
    @GetMapping("/telegram/contacts")
    public TelegramDirectory telegramContacts() {
        return telegram.directory();
    }

    @PostMapping("/telegram/link")
    public ResponseEntity<Void> linkTelegram(@RequestBody TelegramLink body) {
        telegram.link(body);
        return ResponseEntity.noContent().build();
    }

    /** Membrii serverului, cu user id-ul lor - de aici se leaga destinatarii. */
    @GetMapping("/discord/members")
    public DiscordDirectory discordMembers() {
        return discord.directory();
    }

    @PostMapping("/discord/link")
    public ResponseEntity<Void> linkDiscord(@RequestBody DiscordLink body) {
        discord.link(body);
        return ResponseEntity.noContent().build();
    }

    /** Validation failures carry a message the UI shows verbatim. */
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> badRequest(IllegalArgumentException e) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of("message", e.getMessage()));
    }
}
