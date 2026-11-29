import { useState } from 'react';
import { Link } from 'react-router-dom';
import {
  BoxScore, BoxScoreDialog, Feedback, Panel, phases, RequestState,
  ResultLink, seasonLabel, TeamFilter, useAction, useResource,
} from './common.jsx';

const advanceOptions = [
  ['NEXT_TEAM_GAME', '내 구단 다음 경기'],
  ['ONE_DAY', '하루 진행'],
  ['ONE_WEEK', '일주일 진행'],
  ['ONE_MONTH', '한 달 진행'],
  ['TRADE_DEADLINE', '트레이드 마감일까지'],
  ['REGULAR_SEASON_END', '정규시즌 종료까지'],
];

export function GamesPage(props) {
  return <Games key={props.game.save.id} {...props} />;
}

function Games({ game, dashboard, api, mutate, club, busy, revision, teams }) {
  const team = game.save.teamCode;
  const opponents = teams.filter(item => item.code !== team);
  const [opponent, setOpponent] = useState(opponents[0]?.code || '');
  const [opened, setOpened] = useState(null);
  const [practice, setPractice] = useState(null);
  const { run, feedback } = useAction();
  const canPlay = !game.save.finished;
  const playoffs = dashboard.phase === 'PLAYOFFS';
  const liveSeason = dashboard.phase === 'REGULAR_SEASON';
  const next = liveSeason ? dashboard.nextTeamGame : null;
  const history = useResource(api, '/matches/history?' + new URLSearchParams({
    year: dashboard.seasonEndYear, team, type: 'REGULAR_SEASON', sort: 'desc', size: 1,
  }), revision);
  const runAdvance = action => run(() => mutate('/season/advance', { method: 'POST', body: { action } }), '시즌 진행 결과를 저장했습니다.');
  const beginPractice = async () => {
    const result = await run(() => mutate('/matches', { method: 'POST', body: { opponentTeamCode: opponent } }), '연습 경기 결과를 저장했습니다.');
    if (result) setPractice(result);
  };

  return (
    <>
      <Panel title="경기 진행" description="내 구단의 다음 경기를 진행하거나 날짜 단위로 시즌을 빠르게 진행합니다.">
        <p className="muted">{seasonLabel(dashboard.seasonEndYear)} · {dashboard.gameDate} · {phases[dashboard.phase]}</p>
        {next
          ? <div className="recent-score">
            <div><span className="muted">다음 경기 · {next.gameDate}</span><strong>{club(next.awayTeamCode)} @ {club(next.homeTeamCode)}</strong></div>
            {canPlay && <button type="button" disabled={busy} onClick={() => run(
              () => mutate('/season/games/' + next.id + '/simulate'), '경기 결과를 저장했습니다.'
            )}>이 경기 시뮬레이션</button>}
          </div>
          : playoffs ? <Link to="/playoffs">플레이오프 진행</Link> : <p>예정된 정규시즌 경기가 없습니다.</p>}
        {canPlay && !playoffs && <div className="actions">
          {advanceOptions.map(([action, label]) => {
            const simpleCalendar = ['ONE_DAY', 'ONE_WEEK', 'ONE_MONTH'].includes(action);
            const applies = simpleCalendar || liveSeason && action === 'NEXT_TEAM_GAME' && Boolean(next)
              || dashboard.phase === 'REGULAR_SEASON' && ['TRADE_DEADLINE', 'REGULAR_SEASON_END'].includes(action);
            return <button key={action} type="button" disabled={busy || !applies} onClick={() => runAdvance(action)}>{label}</button>;
          })}
        </div>}
        <Feedback feedback={feedback} />
      </Panel>
      <Panel title="최근 정규시즌 경기 결과">
        <RequestState state={history}>{data => data.latest
          ? <ResultLink match={data.latest} team={team} club={club} onOpen={setOpened} />
          : <p className="muted">완료된 경기가 없습니다.</p>
        }</RequestState>
        <Link to="/schedule">경기 일정 및 전체 기록 보기</Link>
      </Panel>
      {canPlay && <Panel title="연습 경기" description="상대 구단을 지정해 전술을 시험합니다. 연습 경기 스코어는 정규시즌 순위에 반영되지 않습니다.">
        <div className="filters">
          <TeamFilter teams={opponents} value={opponent} onChange={setOpponent} label="상대 구단" allowAll={false} />
          <button type="button" disabled={busy || !opponent} onClick={beginPractice}>연습 경기 진행</button>
          <Link to="/lineup">라인업 및 전술 설정</Link>
        </div>
        {practice && <BoxScore data={practice} club={club} />}
      </Panel>}
      {opened && <BoxScoreDialog api={api} matchId={opened} onClose={() => setOpened(null)} club={club} />}
    </>
  );
}
