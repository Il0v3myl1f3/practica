package md.mud.notificari.web.rest;

import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import md.mud.notificari.service.app.AppDtos.TemplateView;
import md.mud.notificari.service.app.TemplateAppService;
import md.mud.notificari.service.app.TemplateArchiveService;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** Ecranul Sabloane, cu export/import ca arhiva ZIP. */
@RestController
@RequestMapping("/api/app")
public class TemplateAppResource {

    private final TemplateAppService app;
    private final TemplateArchiveService archive;

    public TemplateAppResource(TemplateAppService app, TemplateArchiveService archive) {
        this.app = app;
        this.archive = archive;
    }

    @GetMapping("/templates")
    public List<TemplateView> templates() {
        return app.templates();
    }

    @PostMapping("/templates")
    public TemplateView createTemplate(@RequestBody TemplateView body) {
        return app.createTemplate(body);
    }

    @PutMapping("/templates/{id}")
    public TemplateView updateTemplate(@PathVariable Long id, @RequestBody TemplateView body) {
        return app.updateTemplate(id, body);
    }

    @DeleteMapping("/templates/{id}")
    public ResponseEntity<Void> deleteTemplate(@PathVariable Long id) {
        app.deleteTemplate(id);
        return ResponseEntity.noContent().build();
    }

    /** Toate sabloanele, ca arhiva ZIP cu cate un fisier HTML fiecare. */
    @GetMapping(value = "/templates/export", produces = "application/zip")
    public ResponseEntity<byte[]> exportTemplates() {
        byte[] zip = archive.export(app.templates());
        String name = "sabloane-" + LocalDate.now() + ".zip";
        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(name).build().toString())
            .body(zip);
    }

    @PostMapping(value = "/templates/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public List<TemplateView> importTemplates(@RequestPart("file") MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("Nu ai ales niciun fisier.");
        }
        try (InputStream in = file.getInputStream()) {
            return app.importTemplates(archive.read(in));
        } catch (IOException e) {
            throw new IllegalArgumentException("Fisierul nu a putut fi citit.");
        }
    }

    /** Validation failures carry a message the UI shows verbatim. */
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> badRequest(IllegalArgumentException e) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of("message", e.getMessage()));
    }
}
