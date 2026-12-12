package wenrun.webStation.http;

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.json.JsonMapper;
import wenrun.webStation.account.SessionIdentity;
import wenrun.webStation.transfer.WorkspaceTransferService;

@RestController
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
class WorkspaceTransferController {
    private final WorkspaceTransferService transfer;
    private final JsonMapper json;

    /** 绑定仅处理当前会话工作区的个人备份服务。 */
    WorkspaceTransferController(WorkspaceTransferService transfer, JsonMapper json) {
        this.transfer = transfer;
        this.json = json;
    }

    /** 导出本人已保存的导航快照作为附件；不包装文件、不接受工作区或所有者参数。 */
    @GetMapping("/api/me/exports/workspace")
    ResponseEntity<byte[]> download(@AuthenticationPrincipal SessionIdentity identity) {
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename("webstation-workspace.json").build().toString())
                .header("X-WebStation-Backup-Owner", identity.username())
                .body(transfer.export(identity));
    }

    /** 登录并通过 CSRF 后验证整个 JSON，仅创建绑定本人及当前修订号的限期预检单。 */
    @PostMapping(value = "/api/me/imports/preview", consumes = {MediaType.APPLICATION_JSON_VALUE, MediaType.APPLICATION_OCTET_STREAM_VALUE})
    ResponseEntity<WorkspaceTransferService.Preview> preview(@AuthenticationPrincipal SessionIdentity identity,
                                                             HttpServletRequest request) throws IOException {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(transfer.preview(identity, request.getContentLengthLong(), request.getInputStream()));
    }

    /** 明确确认后整体替换本人导航配置；验证归属、期限和修订，同一成功单可重试读取结果。 */
    @PostMapping(value = "/api/me/imports/{id}/commit", consumes = MediaType.APPLICATION_JSON_VALUE)
    WorkspaceTransferService.Restored commit(@AuthenticationPrincipal SessionIdentity identity, @PathVariable String id,
                                               HttpServletRequest request) throws IOException {
        var body = JsonRequest.read(request, json, "confirm");
        return transfer.commit(identity, id, Boolean.TRUE.equals(JsonRequest.optionalBoolean(body, "confirm")));
    }
}
