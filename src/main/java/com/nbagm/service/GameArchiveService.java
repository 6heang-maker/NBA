package com.nbagm.service;

import com.nbagm.entity.FreeAgentOffer;
import com.nbagm.entity.GamePlayer;
import com.nbagm.entity.PlayoffRound;
import com.nbagm.repository.FreeAgentOfferRepository;
import com.nbagm.season.SeasonRules;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.*;

@Service
public class GameArchiveService {
    private final GameService games;
    private final SeasonService seasons;
    private final PlayerStatisticsService statistics;
    private final TradeService trades;
    private final DraftService drafts;
    private final OffseasonService offseasons;
    private final FreeAgentOfferRepository offers;

    public GameArchiveService(GameService games, SeasonService seasons, PlayerStatisticsService statistics,
                              TradeService trades, DraftService drafts, OffseasonService offseasons,
                              FreeAgentOfferRepository offers) {
        this.games = games;
        this.seasons = seasons;
        this.statistics = statistics;
        this.trades = trades;
        this.drafts = drafts;
        this.offseasons = offseasons;
        this.offers = offers;
    }

    @Transactional(readOnly = true)
    public Summary summary(String key, UUID id) {
        var game = games.load(key, id);
        if (!game.save().isFinished()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "2021–22 파이널을 마치면 최종 결과를 볼 수 있습니다.");
        }
        String team = game.save().getTeamCode();
        List<SeasonResult> results = new ArrayList<>();
        List<DraftResult> draftResults = new ArrayList<>();
        List<Retirement> retired = new ArrayList<>();
        for (int year = SeasonRules.FIRST_YEAR; year <= SeasonRules.LAST_YEAR; year++) {
            results.add(season(key, id, year, team));
            if (year == SeasonRules.LAST_YEAR) break;
            var draft = drafts.view(key, id, year);
            draftResults.add(new DraftResult(year, draft.draftEndedOn(), draft.results()));
            for (var player : offseasons.progress(key, id, year)) {
                if (player.retired()) retired.add(new Retirement(year, player.name(), player.age(), player.previousTeam(),
                        player.newRatings().overall(), player.regularSeconds(), player.regularPoints()));
            }
        }
        int wins = results.stream().mapToInt(result -> result.standing().wins()).sum();
        int losses = results.stream().mapToInt(result -> result.standing().losses()).sum();
        long appearances = results.stream().filter(SeasonResult::madePlayoffs).count();
        long titles = results.stream().filter(result -> team.equals(result.champion())).count();
        var signings = offers.findByContestSaveIdAndStatus(id, FreeAgentOffer.Status.WON).stream()
                .map(GameArchiveService::signing).sorted(Comparator.comparing(Signing::date).thenComparing(Signing::playerName))
                .toList();
        return new Summary(team, game.save().getGameDate(), wins, losses, wins / (double) (wins + losses), appearances,
                titles, results, trades.history(key, id), draftResults, signings, game.roster(), retired);
    }

    private SeasonResult season(String key, UUID id, int year, String team) {
        var standing = seasons.standings(key, id, year).values().stream().flatMap(Collection::stream)
                .filter(row -> team.equals(row.teamCode())).findFirst().orElseThrow();
        var bracket = seasons.playoffs(key, id, year);
        String winner = bracket.stream().filter(round -> round.round() == PlayoffRound.NBA_FINAL && round.complete())
                .map(SeasonService.SeriesView::winnerTeam).findFirst().orElseThrow();
        boolean madePlayoffs = bracket.stream().anyMatch(round -> round.round() == PlayoffRound.FIRST_ROUND
                && (team.equals(round.higherSeedTeam()) || team.equals(round.lowerSeedTeam())));
        return new SeasonResult(year, standing, winner, madePlayoffs, statistics.teamLeaders(id, year, team));
    }

    private static Signing signing(FreeAgentOffer offer) {
        var contest = offer.getContest();
        return new Signing(contest.getResolvedOn(), contest.getPlayer().getName(), offer.getTeamCode(),
                offer.getAnnualSalary(), offer.getContractYears(), offer.startYear());
    }

    public record Summary(String teamCode, LocalDate endDate, int wins, int losses, double winPercentage,
                          long playoffAppearances, long titles, List<SeasonResult> seasons, List<TradeService.TradeView> trades,
                          List<DraftResult> drafts, List<Signing> signings, List<GamePlayer.View> roster, List<Retirement> retired) {}
    public record SeasonResult(int year, StandingsService.StandingView standing, String champion, boolean madePlayoffs,
                               List<PlayerStatisticsService.PlayerSeasonStat> leaders) {}
    public record DraftResult(int year, LocalDate date, List<DraftService.RightView> picks) {}
    public record Signing(LocalDate date, String playerName, String teamCode, long annualSalary, int years, int startYear) {}
    public record Retirement(int year, String playerName, int age, String lastTeam, int overall, long seconds, long points) {}
}
