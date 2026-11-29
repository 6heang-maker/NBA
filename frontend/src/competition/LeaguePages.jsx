import { useState } from 'react';
import { Link } from 'react-router-dom';
import { matchesPlayerName, playerName } from '../names/playerNames.js';
import { Help } from '../ui.jsx';
import {
  conferences, DateFilter, decimal, EmptyRow, Panel, percentage, phases,
  RequestState, seasonLabel, Table, useResource,
} from './common.jsx';
import { PlayoffTable } from './PlayoffsPage.jsx';

const currency = new Intl.NumberFormat('en-US', { style: 'currency', currency: 'USD', maximumFractionDigits: 0 });

export function DashboardPage({ game, dashboard, finances, club }) {
  const team = game.save.teamCode;
  const standing = Object.values(dashboard.standings).flat().find(entry => entry.teamCode === team);
  const budget = finances?.teams.find(entry => entry.teamCode === team)?.budget;
  const next = dashboard.nextTeamGame;
  return (
    <>
      <Panel title={club(team) + ' 대시보드'} description="현재 시즌과 구단의 핵심 정보를 확인하고 다음 운영 작업으로 이동합니다.">
        <div className="competition-metrics">
          <article><span>시즌 단계</span><strong>{phases[dashboard.phase]}</strong></article>
          <article><span>정규시즌 전적</span><strong>{standing?.wins ?? 0}승 {standing?.losses ?? 0}패</strong></article>
          <article><span>선수단</span><strong>{game.roster.length}명</strong></article>
          <article><span>남은 샐러리캡 <Help term="샐러리캡" /></span><strong>{budget ? currency.format(budget.capRoom) : '—'}</strong></article>
        </div>
        <div className="league-progress">
          <label htmlFor="regular-progress">리그 정규시즌 · {dashboard.regularGamesCompleted}/{dashboard.regularGamesTotal}경기</label>
          <progress id="regular-progress" max={dashboard.regularGamesTotal} value={dashboard.regularGamesCompleted} />
        </div>
      </Panel>
      <Panel title="다음 경기">
        {next
          ? <div className="recent-score">
            <div><span className="muted">{next.gameDate}</span><strong>{club(next.awayTeamCode)} @ {club(next.homeTeamCode)}</strong></div>
            <Link to={next.matchType === 'PLAYOFF' ? '/playoffs' : '/games'}>경기 진행</Link>
          </div>
          : <p>{dashboard.champion ? club(dashboard.champion) + ' 우승' : '예정된 내 구단 경기가 없습니다.'}</p>}
      </Panel>
    </>
  );
}

function StandingsTables({ standings, team, club }) {
  const columns = ['순위', '구단', '승', '패', '승률', '득실차', '홈 전적', '원정 전적', '컨퍼런스 전적'];
  return Object.entries(standings).map(([conference, rows]) => (
    <section className="conference-table" key={conference}>
      <h3>{conferences[conference]} 컨퍼런스</h3>
      <Table label={conferences[conference] + ' 순위'} headings={columns}>
        {rows.map(entry => <tr className={entry.teamCode === team ? 'owned-standing' : undefined} key={entry.teamCode}>
          <td>{entry.rank}</td>
          <th scope="row">{club(entry.teamCode)}{entry.teamCode === team && <span className="muted"> · 내 구단</span>}</th>
          <td>{entry.wins}</td><td>{entry.losses}</td><td>{percentage(entry.winPercentage)}</td>
          <td>{entry.pointDifferential > 0 ? '+' : ''}{entry.pointDifferential}</td>
          <td>{entry.homeWins}–{entry.homeLosses}</td><td>{entry.awayWins}–{entry.awayLosses}</td>
          <td>{entry.conferenceWins}–{entry.conferenceLosses}</td>
        </tr>)}
        {rows.length === 0 && <EmptyRow span={columns.length} />}
      </Table>
    </section>
  ));
}

export function StandingsPage({ game, dashboard, club }) {
  return (
    <Panel title="리그 순위" description="동부와 서부의 정규시즌 순위, 승패, 홈·원정 전적을 비교합니다.">
      <StandingsTables standings={dashboard.standings} team={game.save.teamCode} club={club} />
    </Panel>
  );
}

const statsSort = {
  POINTS: '평균 득점', MINUTES: '평균 출전 시간', REBOUNDS: '평균 리바운드', ASSISTS: '평균 어시스트',
  STEALS: '평균 스틸', BLOCKS: '평균 블록', FG_PERCENTAGE: '야투 성공률', THREE_PERCENTAGE: '3점 성공률',
};

export function PlayerStatsPage(props) {
  return <StatsPage key={props.game.save.id} {...props} />;
}

function StatsPage({ game, dashboard, ...props }) {
  const [year, setYear] = useState(dashboard.seasonEndYear);
  return (
    <Panel title="선수 통계" description="시즌과 경기 유형을 선택해 경기당 기록을 비교하세요. 영어 또는 한국어 선수명과 구단명으로 검색할 수 있습니다.">
      <div className="filters"><DateFilter currentYear={dashboard.seasonEndYear} value={year} onChange={setYear} /></div>
      <PlayerStats key={year} year={year} {...props} />
    </Panel>
  );
}

function SeasonStatDetails({ player }) {
  return <details>
    <summary>더보기</summary>
    <p>선발 {player.starts}경기 · 총 {decimal(player.totalSeconds / 60)}분</p>
    <p>득점 {player.totalPoints} · 리바운드 {player.totalRebounds} · 어시스트 {player.totalAssists}<br />
      스틸 {player.totalSteals} · 블록 {player.totalBlocks} · 턴오버 {player.totalTurnovers}</p>
    <p>성공/시도 · 야투 {player.fieldGoalsMade}/{player.fieldGoalsAttempted} · 3점 {player.threePointersMade}/{player.threePointersAttempted}
      {' · 자유투 '}{player.freeThrowsMade}/{player.freeThrowsAttempted}</p>
  </details>;
}

function PlayerStats({ year, api, club, revision }) {
  const [type, setType] = useState('REGULAR_SEASON');
  const [sort, setSort] = useState('POINTS');
  const [search, setSearch] = useState('');
  const [page, setPage] = useState(0);
  const stats = useResource(api, '/season/player-stats?' + new URLSearchParams({ year, type, sort }), revision);
  const size = 30;
  const columns = ['순위', '선수', '구단', '경기', '분', '득점', '리바운드', '어시스트', '스틸', '블록', '야투율', '3점 성공률', '자유투율', '누적 기록'];
  return (
    <>
      <div className="filters">
        <label>경기 종류<select value={type} onChange={event => { setType(event.target.value); setPage(0); }}>
          <option value="REGULAR_SEASON">정규시즌</option><option value="PLAYOFF">플레이오프</option>
        </select></label>
        <label>정렬<select value={sort} onChange={event => { setSort(event.target.value); setPage(0); }}>
          {Object.entries(statsSort).map(([key, label]) => <option key={key} value={key}>{label}</option>)}
        </select></label>
        <label>선수 또는 구단 검색<input type="search" value={search} placeholder="영어·한국어 선수명"
          onChange={event => { setSearch(event.target.value); setPage(0); }} /></label>
      </div>
      <RequestState state={stats}>{players => {
        const teamText = player => String(player.teamCode || '').split(' / ').filter(Boolean).map(code => club(code)).join(' / ');
        const query = search.trim().toLowerCase();
        const filtered = players.filter(player => matchesPlayerName(player, query)
          || (String(player.teamCode || '') + ' ' + teamText(player)).toLowerCase().includes(query));
        const pageCount = Math.max(1, Math.ceil(filtered.length / size));
        const currentPage = Math.min(page, pageCount - 1);
        return <>
          <Table label="선수 통계" headings={columns}>
            {filtered.slice(currentPage * size, (currentPage + 1) * size).map(player => (
              <tr key={player.playerId}>
                <td>{player.rank}</td><th scope="row">{playerName(player)}</th><td>{teamText(player) || '—'}</td><td>{player.games}</td>
                <td>{decimal(player.minutesPerGame)}</td><td>{decimal(player.pointsPerGame)}</td><td>{decimal(player.reboundsPerGame)}</td>
                <td>{decimal(player.assistsPerGame)}</td><td>{decimal(player.stealsPerGame)}</td><td>{decimal(player.blocksPerGame)}</td>
                <td>{percentage(player.fieldGoalPercentage)}</td><td>{percentage(player.threePointPercentage)}</td><td>{percentage(player.freeThrowPercentage)}</td>
                <td><SeasonStatDetails player={player} /></td>
              </tr>
            ))}
            {filtered.length === 0 && <EmptyRow span={columns.length}>조건에 맞는 경기 기록이 없습니다.</EmptyRow>}
          </Table>
          <div className="pagination" aria-label="선수 통계 페이지">
            <button type="button" disabled={currentPage <= 0} onClick={() => setPage(currentPage - 1)}>이전</button>
            <span aria-live="polite">{currentPage + 1} / {pageCount}</span>
            <button type="button" disabled={currentPage >= pageCount - 1} onClick={() => setPage(currentPage + 1)}>다음</button>
          </div>
        </>;
      }}</RequestState>
    </>
  );
}

export function ArchivesPage(props) {
  return <Archives key={props.game.save.id} {...props} />;
}

function Archives({ game, dashboard, api, club, revision }) {
  const latest = ['COMPLETE', 'OFFSEASON'].includes(dashboard.phase) ? dashboard.seasonEndYear : dashboard.seasonEndYear - 1;
  const [selectedYear, setYear] = useState(latest);
  const [section, setSection] = useState('standings');
  const year = Math.min(selectedYear >= 2019 ? selectedYear : latest, latest);
  const names = { standings: '순위', playoffs: '플레이오프', stats: '선수 통계' };
  const archive = useResource(api, latest >= 2019 && section !== 'stats' ? '/season/' + section + '?year=' + year : null, revision);
  return (
    <Panel title="이전 시즌 기록" description="시즌을 선택해 순위, 플레이오프 대진, 선수 기록과 경기 결과를 다시 확인합니다.">
      {latest < 2019 ? <p className="muted">첫 시즌을 마치면 기록을 볼 수 있습니다.</p> : <>
        <div className="filters">
          <DateFilter currentYear={latest} value={year} onChange={setYear} />
          <label>기록 종류<select value={section} onChange={event => setSection(event.target.value)}>
            {Object.entries(names).map(([key, value]) => <option key={key} value={key}>{value}</option>)}
          </select></label>
          <Link to={'/schedule?year=' + year}>{seasonLabel(year)} 경기 결과 보기</Link>
        </div>
        {section === 'stats'
          ? <PlayerStats key={year} year={year} api={api} club={club} revision={revision} />
          : <RequestState state={archive}>{record => section === 'standings'
            ? <StandingsTables standings={record} team={game.save.teamCode} club={club} />
            : <PlayoffTable series={record} club={club} />
          }</RequestState>}
      </>}
    </Panel>
  );
}
