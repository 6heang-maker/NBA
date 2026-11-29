import { useEffect, useRef, useState } from 'react';
import { playerName } from '../names/playerNames.js';

export const kinds = { REGULAR_SEASON: '정규시즌', PLAYOFF: '플레이오프', PRACTICE: '연습 경기' };
export const phases = { ...kinds, PLAYOFFS: '플레이오프', COMPLETE: '시즌 종료', OFFSEASON: '오프시즌' };
export const conferences = { EAST: '동부', WEST: '서부', FINAL: '파이널' };
export const roundTitles = {
  FIRST_ROUND: '1라운드',
  SECOND_ROUND: '2라운드',
  CONFERENCE_FINAL: '컨퍼런스 결승',
  NBA_FINAL: 'NBA 파이널',
};
export const tactics = {
  offenseStyle: { BALANCED: '균형 공격', THREE_POINT: '3점슛 중심', INSIDE: '골밑 중심', FEATURED: '핵심 선수 중심' },
  defenseStyle: { NORMAL: '일반 수비', PRESS: '압박 수비', PAINT: '골밑 중심 수비' },
  paceStyle: { FAST: '빠른 공격', NORMAL: '보통', SLOW: '느린 공격' },
};

export function seasonLabel(year) {
  return (year - 1) + '–' + String(year).slice(-2);
}

export function percentage(value) {
  return Number.isFinite(value) ? (value * 100).toFixed(1) + '%' : '—';
}

export function decimal(value) {
  return Number.isFinite(value) ? value.toFixed(1) : '—';
}

export function useResource(api, path, revision) {
  const [state, setState] = useState({});
  useEffect(() => {
    if (!path) return undefined;
    let active = true;
    const controller = new AbortController();
    setState({ path, revision });
    api(path, { signal: controller.signal }).then(data => {
      if (active) setState({ path, revision, data });
    }).catch(error => {
      if (active) setState({ path, revision, error: error.message });
    });
    return () => {
      active = false;
      controller.abort();
    };
  }, [api, path, revision]);
  return state.path === path && state.revision === revision ? state : {};
}

export function useAction() {
  const [feedback, setFeedback] = useState(null);
  async function run(operation, success) {
    setFeedback(null);
    try {
      const result = await operation();
      if (success) setFeedback({ success });
      return result;
    } catch (error) {
      setFeedback({ error: error.message });
      return undefined;
    }
  }
  return { run, feedback };
}

export function RequestState({ state, children }) {
  if (state.error) return <p className="error" role="alert">{state.error}</p>;
  if (state.data === undefined) return <p className="muted" role="status">불러오는 중입니다.</p>;
  return children(state.data);
}

export function Feedback({ feedback }) {
  if (!feedback) return null;
  return feedback.error
    ? <p className="error" role="alert">{feedback.error}</p>
    : <p className="notice" role="status">{feedback.success}</p>;
}

export function Panel({ title, description, children }) {
  return (
    <section className="panel competition-panel">
      {title && <h2>{title}</h2>}
      {description && <p className="muted">{description}</p>}
      {children}
    </section>
  );
}

export function Table({ headings, children, label }) {
  return (
    <div className="table-wrap">
      <table aria-label={label}>
        <thead><tr>{headings.map((heading, index) => <th key={index} scope="col">{heading}</th>)}</tr></thead>
        <tbody>{children}</tbody>
      </table>
    </div>
  );
}

export function EmptyRow({ span, children = '기록이 없습니다.' }) {
  return <tr><td colSpan={span} className="muted">{children}</td></tr>;
}

export function DateFilter({ currentYear, value, onChange, firstYear = 2019, label = '시즌' }) {
  const years = Array.from({ length: Math.max(0, currentYear - firstYear + 1) }, (_, index) => currentYear - index);
  return (
    <label>{label}
      <select aria-label={label} value={value} onChange={event => onChange(Number(event.target.value))}>
        {years.map(year => <option key={year} value={year}>{seasonLabel(year)}</option>)}
      </select>
    </label>
  );
}

export function TeamFilter({ teams, value, onChange, allowAll = true, label = '구단' }) {
  return (
    <label>{label}
      <select aria-label={label} value={value} onChange={event => onChange(event.target.value)}>
        {allowAll && <option value="">리그 전체</option>}
        {teams.map(team => <option key={team.code} value={team.code}>{team.name}</option>)}
      </select>
    </label>
  );
}

export function Outcome({ match, team }) {
  if (!team || ![match.homeTeamCode, match.awayTeamCode].includes(team)) return '—';
  const result = team === match.homeTeamCode ? match.homeScore - match.awayScore : match.awayScore - match.homeScore;
  if (!result) return '—';
  return result > 0 ? <span className="outcome win">승</span> : <span className="outcome loss">패</span>;
}

export function ResultLink({ match, club, team, onOpen }) {
  return (
    <div className="recent-score">
      <div>
        <span className="muted">{match.gameDate} · {kinds[match.matchType] || '경기'}</span>
        <strong>{club(match.awayTeamCode)} {match.awayScore}–{match.homeScore} {club(match.homeTeamCode)}</strong>
      </div>
      <span className="recent-score-result"><Outcome match={match} team={team} /></span>
      <button type="button" onClick={() => onOpen(match.id)}>박스스코어</button>
    </div>
  );
}

export function BoxScoreDialog({ api, matchId, onClose, club }) {
  const dialog = useRef(null);
  const state = useResource(api, matchId ? '/matches/' + matchId : null);
  useEffect(() => {
    const node = dialog.current;
    if (node && !node.open) node.showModal();
  }, []);
  return (
    <dialog className="box-score-dialog" ref={dialog} aria-labelledby="box-score-title" onCancel={onClose}
      onClick={event => { if (event.target === event.currentTarget) onClose(); }}>
      <article className="box-score-body">
        <header className="box-score-header">
          <h2 id="box-score-title">경기 박스스코어</h2>
          <button type="button" onClick={onClose} autoFocus>닫기</button>
        </header>
        <RequestState state={state}>{data => <BoxScore data={data} club={club} />}</RequestState>
      </article>
    </dialog>
  );
}

export function BoxScore({ data, club }) {
  const { match, homePeriodScores, awayPeriodScores, boxScore } = data;
  return (
    <div className="box-score">
      <div className="match-score">
        <strong>{club(match.awayTeamCode)} {match.awayScore}–{match.homeScore} {club(match.homeTeamCode)}</strong>
        <span className="muted">{match.gameDate} · {kinds[match.matchType]}{match.overtimeCount ? ' · 연장 ' + match.overtimeCount + '회' : ''}</span>
      </div>
      <Table headings={['구단', ...homePeriodScores.map((_, index) => index < 4 ? (index + 1) + 'Q' : (index - 3) + 'OT'), '합계']} label="쿼터 점수">
        <tr><th scope="row">{club(match.awayTeamCode)}</th>{awayPeriodScores.map((score, i) => <td key={i}>{score}</td>)}<td>{match.awayScore}</td></tr>
        <tr><th scope="row">{club(match.homeTeamCode)}</th>{homePeriodScores.map((score, i) => <td key={i}>{score}</td>)}<td>{match.homeScore}</td></tr>
      </Table>
      {[match.awayTeamCode, match.homeTeamCode].map(team => (
        <section key={team}>
          <h3>{club(team)}</h3>
          <Table label={club(team) + ' 선수 기록'} headings={['선수', '선발', '분', '득점', '리바운드', '어시스트', '스틸', '블록', '턴오버', '파울', '야투', '3점', '자유투']}>
            {boxScore.filter(stat => stat.teamCode === team).map(stat => (
              <tr key={stat.playerId}>
                <th scope="row">{playerName(stat)}</th>
                <td>{stat.starter ? '선발' : '—'}</td><td>{decimal(stat.secondsPlayed / 60)}</td>
                <td>{stat.points}</td><td>{stat.rebounds}</td><td>{stat.assists}</td><td>{stat.steals}</td><td>{stat.blocks}</td>
                <td>{stat.turnovers}</td><td>{stat.fouls}</td>
                <td>{stat.fieldGoalsMade}/{stat.fieldGoalsAttempted}</td>
                <td>{stat.threePointersMade}/{stat.threePointersAttempted}</td>
                <td>{stat.freeThrowsMade}/{stat.freeThrowsAttempted}</td>
              </tr>
            ))}
          </Table>
        </section>
      ))}
    </div>
  );
}
