package com.nbagm.controller;

import com.nbagm.entity.ContractActivity;
import com.nbagm.market.ContractTerms;
import com.nbagm.service.*;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/saves/{saveId}/market")
public class MarketController {
    private final MarketStateService market;
    private final TradeService trades;
    private final FreeAgencyService freeAgency;
    private final PlayerContractService contracts;

    public MarketController(MarketStateService market, TradeService trades, FreeAgencyService freeAgency,
                            PlayerContractService contracts) {
        this.market = market;
        this.trades = trades;
        this.freeAgency = freeAgency;
        this.contracts = contracts;
    }

    @GetMapping("/finances")
    public MarketStateService.FinanceView finances(@RequestHeader(value = "X-Save-Key", required = false) String key,
                                                   @PathVariable UUID saveId) {
        return market.finances(key, saveId);
    }

    @GetMapping("/trade-options")
    public TradeService.TradeOptions options(@RequestHeader(value = "X-Save-Key", required = false) String key,
                                              @PathVariable UUID saveId, @RequestParam String partner) {
        return trades.options(key, saveId, partner);
    }

    @PostMapping("/trades/preview")
    public TradeService.TradePreview preview(@RequestHeader(value = "X-Save-Key", required = false) String key,
                                              @PathVariable UUID saveId,
                                              @RequestBody TradeService.TradeRequest request) {
        return trades.preview(key, saveId, request);
    }

    @PostMapping("/trades")
    public TradeService.TradeResult trade(@RequestHeader(value = "X-Save-Key", required = false) String key,
                                          @PathVariable UUID saveId,
                                          @RequestBody TradeService.TradeRequest request) {
        return trades.submit(key, saveId, request);
    }

    @GetMapping("/trades")
    public List<TradeService.TradeView> trades(@RequestHeader(value = "X-Save-Key", required = false) String key,
                                              @PathVariable UUID saveId) {
        return trades.history(key, saveId);
    }

    @GetMapping("/free-agents")
    public FreeAgencyService.MarketView freeAgents(@RequestHeader(value = "X-Save-Key", required = false) String key,
                                                  @PathVariable UUID saveId, @RequestParam(required = false) String position,
                                                  @RequestParam(defaultValue = "OVERALL") FreeAgencyService.AgentSort sort,
                                                  @RequestParam(required = false) String search) {
        return freeAgency.board(key, saveId, position, sort, search);
    }

    @PutMapping("/free-agents/{playerId}/offer")
    public FreeAgencyService.ContestView offer(@RequestHeader(value = "X-Save-Key", required = false) String key,
                                               @PathVariable UUID saveId, @PathVariable Long playerId,
                                               @RequestBody ContractTerms terms) {
        return freeAgency.offer(key, saveId, playerId, terms);
    }

    @DeleteMapping("/free-agents/{playerId}/offer")
    public FreeAgencyService.ContestView cancel(@RequestHeader(value = "X-Save-Key", required = false) String key,
                                                @PathVariable UUID saveId, @PathVariable Long playerId) {
        return freeAgency.cancel(key, saveId, playerId);
    }

    @PostMapping("/roster/{playerId}/release")
    public ContractActivity.View release(@RequestHeader(value = "X-Save-Key", required = false) String key,
                                         @PathVariable UUID saveId, @PathVariable Long playerId) {
        return contracts.release(key, saveId, playerId);
    }

    @PostMapping("/roster/{playerId}/renew")
    public ContractActivity.View renew(@RequestHeader(value = "X-Save-Key", required = false) String key,
                                       @PathVariable UUID saveId, @PathVariable Long playerId,
                                       @RequestBody ContractTerms terms) {
        return contracts.renew(key, saveId, playerId, terms);
    }

    @GetMapping("/contracts")
    public List<ContractActivity.View> contracts(@RequestHeader(value = "X-Save-Key", required = false) String key,
                                                  @PathVariable UUID saveId) {
        return contracts.history(key, saveId);
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String, String>> marketError(ResponseStatusException error) {
        String message = error.getReason() == null ? "요청을 처리할 수 없습니다." : error.getReason();
        return ResponseEntity.status(error.getStatusCode()).body(Map.of("message", message));
    }
}
