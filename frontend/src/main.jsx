import { useState } from 'react';
import { createRoot } from 'react-dom/client';
import { HashRouter, Link, NavLink, Navigate, Route, Routes, useLocation, useNavigate } from 'react-router-dom';
import { GameProvider, useGame } from './game.jsx';
import { RosterPage } from './roster.jsx';
import { Help, terms } from './ui.jsx';
import { DashboardPage, LineupPage, GamesPage, SchedulePage, StandingsPage, PlayerStatsPage, ArchivesPage, FinalResultsPage, PlayoffsPage } from './competition/index.jsx';
import { TradePage, FreeAgentsPage, FinancesPage, DraftPage, OffseasonPage } from './operations/index.jsx';
import './app.css';

const groups = [
  ['게임', [
    ['/saves', '게임 저장', '구단을 선택하고 시작하거나 이 브라우저에 저장된 게임을 이어 하세요.'],
    ['/dashboard', '메인 대시보드', '내 구단의 다음 경기와 시즌 진행 상태를 확인하세요.', DashboardPage],
  ]],
  ['경기', [
    ['/roster', '선수단 관리', '구단별 선수단을 검색하고 개별 능력치와 계약 정보를 비교하세요.', RosterPage],
    ['/lineup', '라인업 및 전술', '선발 다섯 명, 총 출전 시간 240분과 경기 전술을 설정하세요.', LineupPage],
    ['/games', '경기 진행', '예정된 경기를 진행하거나 완료된 경기의 박스스코어를 확인하세요.', GamesPage],
    ['/playoffs', '플레이오프', '시리즈 전적과 대진을 확인하고 포스트시즌 경기를 진행하세요.', PlayoffsPage],
    ['/schedule', '경기 일정', '시즌과 구단을 선택해 경기 일정을 확인하세요.', SchedulePage],
    ['/standings', '리그 순위', '동부와 서부 컨퍼런스 순위 및 승패를 비교하세요.', StandingsPage],
    ['/stats', '선수 통계', '정규시즌과 플레이오프 기록을 시즌별로 검색하고 정렬하세요.', PlayerStatsPage],
  ]],
  ['구단 운영', [
    ['/trade', '트레이드', '선수와 지명권의 가치를 비교한 뒤 거래를 제안하세요.', TradePage],
    ['/fa', 'FA 시장', '자유계약 선수를 검색하고 연봉 및 계약 기간을 제안하세요.', FreeAgentsPage],
    ['/finances', '구단 재정', '연봉과 계약 기간, 샐러리캡 여유를 확인하세요.', FinancesPage],
    ['/draft', '드래프트', '후보의 실제 NBA 이력과 게임 예상 순위를 비교하세요.', DraftPage],
    ['/offseason', '오프시즌', '신인 계약과 부족한 포지션을 확인한 뒤 다음 시즌을 준비하세요.', OffseasonPage],
  ]],
  ['기록과 안내', [
    ['/archives', '이전 시즌 기록', '완료된 시즌의 순위, 기록과 플레이오프를 조회하세요.', ArchivesPage],
    ['/final', '최종 결과', '네 시즌을 마친 뒤 구단 운영 결과와 우승 기록을 확인하세요.', FinalResultsPage],
    ['/help', '설정 및 도움말', '튜토리얼과 주요 용어를 보고 안내 표시 여부를 설정하세요.'],
  ]],
];
const pages = groups.flatMap(([, items]) => items);
const dollars = new Intl.NumberFormat('en-US', { style: 'currency', currency: 'USD', maximumFractionDigits: 0 });

function SavesPage() {
  const { catalog, saves, loading, selected, club, teams, busy, selectGame, createGame } = useGame();
  const [team, setTeam] = useState('');
  const [error, setError] = useState('');
  const navigate = useNavigate();

  async function start() {
    setError('');
    try {
      if (await createGame(team)) navigate('/dashboard');
    } catch (problem) { setError(problem.message); }
  }

  return <>
    <section className="panel save-banner">
      <div><h2>구단 운영 시작</h2>
        <p>{catalog?.dataKind === 'REAL' ? '실제 선수 카탈로그' : '가상 선수 카탈로그'} · 2018–19부터 4시즌</p>
      </div>
      <div className="actions">
        <label>시작 구단 <select value={team} onChange={e => setTeam(e.target.value)} aria-label="시작 구단">
          <option value="">구단 선택</option>
          {teams.map(item => <option key={item.code} value={item.code}>{item.name}</option>)}
        </select></label>
        <button className="primary" disabled={!team || !catalog?.ready || loading || busy} onClick={start}>새 게임</button>
      </div>
    </section>
    {error && <p className="error" role="alert">{error}</p>}
    <section className="panel">
      <h2>저장된 게임</h2>
      {loading ? <p role="status">저장 목록을 불러오는 중입니다.</p> : !saves.length
        ? <p className="muted">아직 저장된 게임이 없습니다.</p>
        : <div className="save-grid">{saves.map(save => <button key={save.id} className="save-card" disabled={busy}
          onClick={() => { if (selectGame(save.id)) navigate('/dashboard'); }}>
          <strong>{club(save.teamCode)}</strong><span>{save.seasonEndYear - 1}–{String(save.seasonEndYear).slice(-2)} · {save.gameDate}</span>
          <small>{save.finished ? '4시즌 완료' : save.id === selected ? '선택한 저장' : '이어하기'}</small>
        </button>)}</div>}
    </section>
  </>;
}

const tutorial = [
  ['배정된 구단 확인', '/dashboard', '구단 이름, 다음 경기, 리그 성적을 확인하세요.'],
  ['선수단 확인', '/roster', '포지션과 능력치를 비교해 주전 후보를 찾으세요.'],
  ['선발 및 전술 설정', '/lineup', '자동 라인업으로 시작해 출전 시간과 전술을 조정하세요.'],
  ['경기 진행', '/games', '다음 경기를 진행하고 박스스코어를 확인하세요.'],
  ['시즌 진행 및 스킵', '/dashboard', '필요한 날짜까지 시즌을 진행하고 최신 순위를 보세요.'],
  ['트레이드와 FA 영입', '/trade', '거래를 비교하고 FA 시장에서 부족한 포지션을 보강하세요.'],
  ['드래프트', '/draft', '로터리와 지명 결과를 확인하고 신인을 선택하세요.'],
  ['다음 시즌 준비', '/offseason', '최소 선수 수와 샐러리캡을 확인한 뒤 다음 시즌을 여세요.'],
];

function Tutorial({ open = false }) {
  return <details className="panel guide" open={open}>
    <summary>처음 시작하는 구단 운영</summary>
    <ol>{tutorial.map(([title, route, detail]) => <li key={title}><Link to={route}>{title}</Link><span>{detail}</span></li>)}</ol>
  </details>;
}

function HelpPage({ hints, setHints }) {
  return <>
    <section className="panel">
      <h2>안내 설정</h2>
      <label className="check-option"><input type="checkbox" checked={hints} onChange={e => setHints(e.target.checked)} /> 대시보드에 다음 행동과 튜토리얼 표시</label>
      <p className="muted">설정은 이 브라우저에서 유지됩니다.</p>
      <p className="muted">선수 이름의 괄호는 한국어 표기입니다. 일부 표기에는 음역을 사용합니다.</p>
    </section>
    <Tutorial open />
    <section className="panel">
      <h2>구단 운영 용어</h2>
      <div className="glossary">{Object.entries(terms).map(([title, detail]) => <details key={title}><summary>{title}</summary><p>{detail}</p></details>)}</div>
    </section>
  </>;
}

function NextAction({ dashboard, game }) {
  const phase = dashboard.phase;
  const next = game.save.finished ? ['/final', '네 시즌 운영 결과를 확인하세요.']
    : phase === 'COMPLETE' || phase === 'OFFSEASON' ? ['/offseason', '시즌을 마쳤습니다. 다음 시즌 준비 단계를 확인하세요.']
      : dashboard.regularGamesCompleted === 0 ? ['/lineup', '선발과 출전 시간을 확인한 뒤 첫 경기를 진행하세요.']
        : phase === 'PLAYOFFS' ? ['/playoffs', '플레이오프 대진과 진행 상태를 확인하세요.']
          : ['/games', '다음 경기 일정과 최근 박스스코어를 확인하세요.'];
  return <section className="panel next-action"><div><h2>다음 행동</h2><p>{next[1]}</p></div><Link className="button primary" to={next[0]}>해당 화면 열기</Link></section>;
}

function Header({ game, dashboard, finances, club }) {
  const teamCode = game?.save.teamCode;
  const standing = Object.values(dashboard?.standings || {}).flat().find(row => row.teamCode === teamCode);
  const room = finances?.teams.find(item => item.teamCode === teamCode)?.budget.capRoom;
  const year = dashboard?.seasonEndYear;
  return <header className="topbar">
    <div className="club-lockup"><span className="club-avatar">{teamCode || 'GM'}</span><div>
      <small>현재 구단</small><strong>{teamCode ? club(teamCode) : '게임 선택'}</strong>
    </div></div>
    {game && <dl className="header-metrics">
      <div><dt>시즌</dt><dd>{year - 1}–{String(year).slice(-2)}</dd></div>
      <div><dt>게임 날짜</dt><dd>{dashboard.gameDate}</dd></div>
      <div><dt>구단 성적</dt><dd><span className="win">{standing?.wins ?? 0}승</span> <span className="loss">{standing?.losses ?? 0}패</span></dd></div>
      <div><dt>남은 샐러리캡 <Help term="샐러리캡" /></dt><dd>{room == null ? '—' : dollars.format(room)}</dd></div>
    </dl>}
  </header>;
}

function App() {
  const state = useGame();
  const { game, dashboard, selected, loading, loadError, retry, busy, message, clearMessage } = state;
  const location = useLocation();
  const [menuOpen, setMenuOpen] = useState(false);
  const [hints, setHintsState] = useState(() => localStorage.getItem('nba-gm-hints') !== 'off');
  function setHints(value) {
    localStorage.setItem('nba-gm-hints', value ? 'on' : 'off');
    setHintsState(value);
  }
  const current = pages.find(([path]) => path === location.pathname);
  const title = current?.[1] || 'NBA GM';

  return <div className="app-frame">
    <aside className={`sidebar${menuOpen ? ' sidebar-open' : ''}`}>
      <div className="brand"><strong>NBA<span> GM</span></strong><button className="menu-toggle" aria-controls="primary-menu" aria-expanded={menuOpen} onClick={() => setMenuOpen(value => !value)}>메뉴</button></div>
      <nav id="primary-menu" aria-label="게임 페이지">
        {groups.map(([label, routes]) => <div className="nav-group" key={label}>
          <span className="nav-label">{label}</span>
          {routes.map(([path, name]) => <NavLink key={path} to={path} onClick={() => setMenuOpen(false)}>{name}</NavLink>)}
        </div>)}
      </nav>
    </aside>
    <div className="workspace">
      <Header {...state} />
      {busy && <div className="busy-banner" role="status"><progress aria-label="작업 진행 중" /> 경기 또는 구단 변경을 저장하고 있습니다.</div>}
      <main>
        <div className="page-heading"><h1>{title}</h1>{current && <p>{current[2]}</p>}</div>
        {loadError && <div className="error" role="alert">{loadError} <button onClick={retry} disabled={busy}>다시 불러오기</button></div>}
        {message && <div className="error" role="alert">{message} <button onClick={clearMessage}>닫기</button></div>}
        <div className="page-body" inert={busy}>
          <Routes>
            <Route path="/" element={<Navigate to={selected ? '/dashboard' : '/saves'} replace />} />
            <Route path="/saves" element={<SavesPage />} />
            <Route path="/help" element={<HelpPage hints={hints} setHints={setHints} />} />
            {pages.filter(([, , , Page]) => Page).map(([path, , , Page]) => <Route key={path} path={path}
              element={!selected && !loading ? <Navigate to="/saves" replace />
                : !game ? <p className="panel" role="status">{loadError ? '저장 정보를 확인할 수 없습니다.' : '선택한 게임을 불러오는 중입니다.'}</p>
                  : <div key={game.save.id}>
                      {path === '/dashboard' && hints && <><NextAction game={game} dashboard={dashboard} /><Tutorial /></>}
                      <Page {...state} />
                    </div>} />)}
            <Route path="*" element={<Navigate to="/" replace />} />
          </Routes>
        </div>
      </main>
    </div>
  </div>;
}

createRoot(document.getElementById('root')).render(
  <HashRouter><GameProvider><App /></GameProvider></HashRouter>
);
