import { useState } from 'react';
import { Link } from 'react-router-dom';
import {
  BoxScoreDialog, conferences, EmptyRow, Feedback, Outcome, Panel, RequestState, ResultLink,
  roundTitles, seasonLabel, Table, useAction, useResource,
} from './common.jsx';

export function PlayoffTable({ series, club, onSkip, busy, team }) {
  const headings = ['단계', '상위 시드', '하위 시드', '시리즈', ...(onSkip ? ['진행'] : [])];
  return (
    <Table headings={headings} label="플레이오프 대진">
      {series.map(item => <tr key={item.id}
        className={team && [item.higherSeedTeam, item.lowerSeedTeam].includes(team) ? 'owned-standing' : undefined}>
        <th scope="row">{item.round === 'NBA_FINAL' ? 'NBA 파이널' : conferences[item.conference] + ' ' + roundTitles[item.round]}</th>
        <td>{item.higherSeed}위 {club(item.higherSeedTeam)}</td>
        <td>{item.lowerSeed}위 {club(item.lowerSeedTeam)}</td>
        <td>{item.higherSeedWins}–{item.lowerSeedWins} · {item.complete ? club(item.winnerTeam) + ' 승리' : item.winsRequired + '선승'}</td>
        {onSkip && <td>{item.complete ? '—' : <button type="button" disabled={busy}
          onClick={() => onSkip(item.id)}>시리즈 스킵</button>}</td>}
      </tr>)}
      {series.length === 0 && <EmptyRow span={headings.length}>플레이오프 대진은 정규시즌 종료 후 결정됩니다.</EmptyRow>}
    </Table>
  );
}

export function PlayoffsPage(props) {
  return <Playoffs key={props.game.save.id + ':' + props.dashboard.seasonEndYear} {...props} />;
}

function Playoffs({ game, dashboard, api, mutate, club, busy, revision }) {
  const [matchId, setMatchId] = useState(null);
  const [expanded, setExpanded] = useState(false);
  const [page, setPage] = useState(0);
  const { run, feedback } = useAction();
  const team = game.save.teamCode;
  const year = dashboard.seasonEndYear;
  const playing = dashboard.phase === 'PLAYOFFS' && !game.save.finished;
  const series = dashboard.playoffs ?? [];
  const openSeries = new Set(series.filter(item => !item.complete).map(item => item.id));
  const schedule = useResource(api, playing ? '/season/schedule?' + new URLSearchParams({ year, type: 'PLAYOFF' }) : null, revision);
  const history = useResource(api, series.length
    ? '/matches/history?' + new URLSearchParams({ year, type: 'PLAYOFF', sort: 'desc', size: 15, page })
    : null, revision);
  const nextTeamGame = dashboard.nextTeamGame?.matchType === 'PLAYOFF' ? dashboard.nextTeamGame : null;
  const play = id => run(() => mutate('/season/games/' + id + '/simulate'), '플레이오프 경기 결과를 저장했습니다.');
  const nextInLeague = schedule.data?.find(match => !match.completed && openSeries.has(match.playoffSeriesId));

  return <>
    <Panel title={seasonLabel(year) + ' 플레이오프'} description="정규시즌 종료 후 확정되는 대진에서 다음 경기나 시리즈를 진행합니다.">
      {dashboard.champion && <p className="positive">NBA 우승 · <strong>{club(dashboard.champion)}</strong></p>}
      {dashboard.phase === 'REGULAR_SEASON' && <Link to="/games">정규시즌 진행</Link>}
      {playing && <>
        <div className="actions">
          <button className="primary" type="button" disabled={busy || !nextTeamGame} onClick={() => play(nextTeamGame.id)}>
            내 구단 다음 경기
          </button>
          <button type="button" disabled={busy || !nextInLeague} onClick={() => play(nextInLeague.id)}>리그 다음 경기</button>
          <button type="button" disabled={busy} onClick={() =>
            run(() => mutate('/season/playoffs/skip'), '플레이오프 전체 결과를 저장했습니다.')}>플레이오프 전체 스킵</button>
          <Link to="/lineup">라인업 및 전술 설정</Link>
        </div>
        {nextTeamGame
          ? <p className="muted">내 구단 다음 경기 · {nextTeamGame.gameDate} · {club(nextTeamGame.awayTeamCode)} @ {club(nextTeamGame.homeTeamCode)}</p>
          : <p className="muted">내 구단의 예정된 플레이오프 경기가 없습니다.</p>}
        {nextInLeague && <p className="muted">리그 다음 경기 · {nextInLeague.gameDate} · {club(nextInLeague.awayTeamCode)} @ {club(nextInLeague.homeTeamCode)}</p>}
        {schedule.error && <p className="error" role="alert">{schedule.error}</p>}
      </>}
      <Feedback feedback={feedback} />
    </Panel>
    <Panel title="플레이오프 대진표">
      <PlayoffTable series={series} club={club} team={team} busy={busy} onSkip={playing
        ? id => run(() => mutate('/season/playoffs/series/' + id + '/skip'), '플레이오프 시리즈 결과를 저장했습니다.')
        : undefined} />
    </Panel>
    {series.length > 0 && <Panel title="완료된 플레이오프 경기">
      <RequestState state={history}>{data => <>
        {data.latest && <ResultLink match={data.latest} team={team} club={club} onOpen={setMatchId} />}
        {data.total > 0
          ? <button type="button" aria-expanded={expanded} aria-controls="playoff-history"
            onClick={() => setExpanded(value => !value)}>
            {expanded ? '완료 경기 접기' : '완료 경기 펼치기'} ({data.total}경기)
          </button>
          : <p className="muted">완료된 플레이오프 경기가 없습니다.</p>}
        {expanded && <div id="playoff-history">
          <Table label="완료된 플레이오프 경기" headings={['날짜', '원정', '홈', '점수', '내 구단', '상세']}>
            {data.items.map(match => <tr key={match.id}>
              <td>{match.gameDate}</td><td>{club(match.awayTeamCode)}</td><td>{club(match.homeTeamCode)}</td>
              <td>{match.awayScore}–{match.homeScore}</td><td><Outcome match={match} team={team} /></td>
              <td><button type="button" onClick={() => setMatchId(match.id)}>박스스코어</button></td>
            </tr>)}
          </Table>
          <div className="pagination" aria-label="플레이오프 기록 페이지">
            <button type="button" disabled={page === 0} onClick={() => setPage(value => value - 1)}>이전</button>
            <span>{data.page + 1} / {Math.max(1, Math.ceil(data.total / data.size))}</span>
            <button type="button" disabled={(page + 1) * data.size >= data.total}
              onClick={() => setPage(value => value + 1)}>다음</button>
          </div>
        </div>}
      </>}</RequestState>
    </Panel>}
    {matchId && <BoxScoreDialog api={api} matchId={matchId} onClose={() => setMatchId(null)} club={club} />}
  </>;
}
