import { useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import {
  BoxScoreDialog, DateFilter, EmptyRow, Feedback, kinds, Outcome, Panel,
  RequestState, ResultLink, Table, TeamFilter, useAction, useResource,
} from './common.jsx';

const upcomingColumns = ['날짜', '종류', '원정', '홈', '진행'];
const completedColumns = ['날짜', '종류', '원정', '홈', '결과', '내 구단', '상세'];

export function SchedulePage(props) {
  return <Schedule key={props.game.save.id} {...props} />;
}

function Schedule({ game, dashboard, api, mutate, club, busy, revision, teams }) {
  const [params, setParams] = useSearchParams();
  const [team, setTeam] = useState(game.save.teamCode);
  const [type, setType] = useState('');
  const [sort, setSort] = useState('desc');
  const [page, setPage] = useState(0);
  const [expanded, setExpanded] = useState(false);
  const [matchId, setMatchId] = useState(null);
  const { run, feedback } = useAction();
  const currentYear = dashboard.seasonEndYear;
  const requestedYear = Number(params.get('year'));
  const year = requestedYear >= 2019 && requestedYear <= currentYear ? requestedYear : currentYear;
  const scope = new URLSearchParams({ year, team });
  const regular = useResource(api, ['', 'REGULAR_SEASON'].includes(type) ? '/season/schedule?' + scope + '&type=REGULAR_SEASON' : null, revision);
  const playoffs = useResource(api, ['', 'PLAYOFF'].includes(type) ? '/season/schedule?' + scope + '&type=PLAYOFF' : null, revision);
  const historyParams = new URLSearchParams({ year, team, type, sort, page, size: 15 });
  const history = useResource(api, '/matches/history?' + historyParams, revision);
  const scheduled = [...(regular.data || []), ...(playoffs.data || [])].filter(match => !match.completed)
    .sort((first, second) => first.gameDate.localeCompare(second.gameDate));
  const scheduleLoading = ['', 'REGULAR_SEASON'].includes(type) && regular.data === undefined
    || ['', 'PLAYOFF'].includes(type) && playoffs.data === undefined;
  const scheduleError = regular.error || playoffs.error;
  const canPlay = !game.save.finished && ['REGULAR_SEASON', 'PLAYOFFS'].includes(dashboard.phase);

  return (
    <>
      <Panel title="경기 일정" description="시즌과 구단을 골라 예정 경기와 완료된 경기 기록을 확인합니다. 완료 경기에서 개인 기록을 열 수 있습니다.">
        <div className="filters">
          <DateFilter currentYear={currentYear} value={year} onChange={value => { setParams({ year: value }); setPage(0); }} />
          <TeamFilter teams={teams} value={team} onChange={value => { setTeam(value); setPage(0); }} />
          <label>경기 종류<select value={type} onChange={event => { setType(event.target.value); setPage(0); }}>
            <option value="">전체 경기</option>
            {Object.entries(kinds).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
          </select></label>
          <label>완료 날짜 정렬<select value={sort} onChange={event => { setSort(event.target.value); setPage(0); }}>
            <option value="desc">최근 날짜부터</option>
            <option value="asc">오래된 날짜부터</option>
          </select></label>
        </div>
        <Feedback feedback={feedback} />
      </Panel>
      <Panel title="최근 경기 결과">
        <RequestState state={history}>{data => data.latest
          ? <ResultLink match={data.latest} club={club} team={team || game.save.teamCode} onOpen={setMatchId} />
          : <p className="muted">선택한 조건에 완료된 경기가 없습니다.</p>
        }</RequestState>
      </Panel>
      <Panel title={'예정된 경기' + (!scheduleLoading ? ' · ' + scheduled.length + '경기' : '')}>
        {scheduleError ? <p className="error" role="alert">{scheduleError}</p> : scheduleLoading
          ? <p className="muted" role="status">일정을 불러오는 중입니다.</p>
          : <Table headings={upcomingColumns} label="예정된 경기">
            {scheduled.map(match => <tr key={match.id}>
              <td>{match.gameDate}</td><td>{kinds[match.matchType]}</td><td>{club(match.awayTeamCode)}</td><td>{club(match.homeTeamCode)}</td>
              <td>{year === currentYear && canPlay && (match.matchType === 'PLAYOFF' || dashboard.phase === 'REGULAR_SEASON')
                ? match.matchType === 'PLAYOFF' ? <Link to="/playoffs">플레이오프 진행</Link>
                : <button type="button" disabled={busy}
                    onClick={() => run(() => mutate('/season/games/' + match.id + '/simulate'), '경기 결과를 저장했습니다.')}>
                    시뮬레이션
                  </button>
                : '—'}</td>
            </tr>)}
            {scheduled.length === 0 && <EmptyRow span={upcomingColumns.length}>선택한 조건에 예정된 경기가 없습니다.</EmptyRow>}
          </Table>}
      </Panel>
      <Panel title="완료된 경기">
        <button type="button" aria-expanded={expanded} aria-controls="completed-games"
          onClick={() => setExpanded(value => !value)}>
          {expanded ? '완료 경기 접기' : '완료 경기 펼치기'}{history.data ? ' (' + history.data.total + '경기)' : ''}
        </button>
        <section id="completed-games" hidden={!expanded}>
          {expanded && <RequestState state={history}>{data =>
            <>
              <Table headings={completedColumns} label="완료된 경기">
                {data.items.map(match => <tr key={match.id}>
                  <td>{match.gameDate}</td><td>{kinds[match.matchType]}</td><td>{club(match.awayTeamCode)}</td><td>{club(match.homeTeamCode)}</td>
                  <td>{match.awayScore}–{match.homeScore}</td><td><Outcome match={match} team={game.save.teamCode} /></td>
                  <td><button type="button" aria-label={match.gameDate + ' ' + club(match.awayTeamCode) + ' 대 ' + club(match.homeTeamCode) + ' 박스스코어'}
                    onClick={() => setMatchId(match.id)}>박스스코어</button></td>
                </tr>)}
                {data.items.length === 0 && <EmptyRow span={completedColumns.length}>선택한 조건에 완료된 경기가 없습니다.</EmptyRow>}
              </Table>
              <div className="pagination" aria-label="완료 경기 페이지">
                <button type="button" disabled={data.page <= 0} onClick={() => setPage(value => value - 1)}>이전</button>
                <span aria-live="polite">{data.page + 1} / {Math.max(1, Math.ceil(data.total / data.size))}</span>
                <button type="button" disabled={(data.page + 1) * data.size >= data.total}
                  onClick={() => setPage(value => value + 1)}>다음</button>
              </div>
            </>
          }</RequestState>}
        </section>
      </Panel>
      {matchId && <BoxScoreDialog api={api} matchId={matchId} onClose={() => setMatchId(null)} club={club} />}
    </>
  );
}
