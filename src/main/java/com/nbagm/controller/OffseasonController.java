package com.nbagm.controller;

import com.nbagm.service.DraftService;
import com.nbagm.service.OffseasonService;
import com.nbagm.service.PlayerDevelopmentService;
import com.nbagm.service.RookieContractService;
import com.nbagm.service.SeasonWriteGuard;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/saves/{saveId}/offseason")
public class OffseasonController {
    private final OffseasonService offseasons;
    private final DraftService draft;
    private final RookieContractService rookieContracts;
    private final SeasonWriteGuard writes;

    public OffseasonController(OffseasonService offseasons, DraftService draft, RookieContractService rookieContracts,
                               SeasonWriteGuard writes) {
        this.offseasons = offseasons;
        this.draft = draft;
        this.rookieContracts = rookieContracts;
        this.writes = writes;
    }

    @GetMapping
    public OffseasonService.Dashboard dashboard(@RequestHeader(value = "X-Save-Key", required = false) String key,
                                               @PathVariable UUID saveId) {
        return offseasons.dashboard(key, saveId);
    }

    @PostMapping
    public OffseasonService.Dashboard begin(@RequestHeader(value = "X-Save-Key", required = false) String key,
                                           @PathVariable UUID saveId) {
        return offseasons.begin(key, saveId);
    }

    @GetMapping("/development")
    public List<PlayerDevelopmentService.DevelopmentView> development(
            @RequestHeader(value = "X-Save-Key", required = false) String key,
            @PathVariable UUID saveId, @RequestParam int year) {
        return offseasons.progress(key, saveId, year);
    }

    @GetMapping("/entrants")
    public OffseasonService.Entrants entrants(@RequestHeader(value = "X-Save-Key", required = false) String key,
                                               @PathVariable UUID saveId, @RequestParam int year) {
        return offseasons.entrants(key, saveId, year);
    }

    @GetMapping("/draft")
    public DraftService.DraftView draft(@RequestHeader(value = "X-Save-Key", required = false) String key,
                                         @PathVariable UUID saveId, @RequestParam(required = false) Integer year) {
        return draft.view(key, saveId, year);
    }

    @PostMapping("/lottery")
    public DraftService.DraftView lottery(@RequestHeader(value = "X-Save-Key", required = false) String key,
                                           @PathVariable UUID saveId) {
        return draft.lottery(key, saveId);
    }

    @PostMapping("/draft/pick")
    public DraftService.DraftView pick(@RequestHeader(value = "X-Save-Key", required = false) String key,
                                        @PathVariable UUID saveId, @RequestBody DraftService.PickRequest request) {
        return draft.select(key, saveId, request);
    }

    @PostMapping("/draft/advance")
    public DraftService.DraftView advance(@RequestHeader(value = "X-Save-Key", required = false) String key,
                                           @PathVariable UUID saveId, @RequestBody DraftAdvance request) {
        return draft.advance(key, saveId, request.mode());
    }

    @PostMapping("/rights/{rightId}/sign")
    public DraftService.RightView sign(@RequestHeader(value = "X-Save-Key", required = false) String key,
                                       @PathVariable UUID saveId, @PathVariable Long rightId) {
        return rookieContracts.resolve(key, saveId, rightId, true);
    }

    @PostMapping("/rights/{rightId}/renounce")
    public DraftService.RightView renounce(@RequestHeader(value = "X-Save-Key", required = false) String key,
                                           @PathVariable UUID saveId, @PathVariable Long rightId) {
        return rookieContracts.resolve(key, saveId, rightId, false);
    }

    @PostMapping("/prepare")
    public OffseasonService.Dashboard prepare(@RequestHeader(value = "X-Save-Key", required = false) String key,
                                               @PathVariable UUID saveId,
                                               @RequestParam(defaultValue = "false") boolean includeUser) {
        return offseasons.prepare(key, saveId, includeUser);
    }

    @PostMapping("/start-next")
    public OffseasonService.Dashboard startNext(@RequestHeader(value = "X-Save-Key", required = false) String key,
                                                 @PathVariable UUID saveId) {
        return writes.run(() -> offseasons.startNextSeason(key, saveId));
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String, String>> reason(ResponseStatusException error) {
        return ResponseEntity.status(error.getStatusCode()).body(Map.of(
                "message", error.getReason() == null ? "요청을 처리할 수 없습니다." : error.getReason()));
    }

    public record DraftAdvance(DraftService.AdvanceMode mode) {}
}
