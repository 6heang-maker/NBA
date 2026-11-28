const status = document.querySelector('#status');
const newGame = document.querySelector('#new-game');
const saves = document.querySelector('#saves');
const opponent = document.querySelector('#opponent');
const teamsByCode = new Map();
const currency = new Intl.NumberFormat('en-US', { style: 'currency', currency: 'USD', maximumFractionDigits: 0 });
const storageKey = 'nba-gm-save-key';
let currentSave;
let currentMatchup;
let currentSeasonPhase;
let catalogKind;
let seasonBusy = false;

const labels = {
  BALANCED: '균형 공격', THREE_POINT: '3점슛 중심', INSIDE: '골밑 중심', FEATURED: '특정 선수 중심',
  NORMAL: '일반 수비', PRESS: '압박 수비', PAINT: '골밑 중심 수비',
  FAST: '빠른 공격', SLOW: '느린 공격'
};

function ownerKey() {
  let key = localStorage.getItem(storageKey);
  if (!key) {
    key = Array.from(crypto.getRandomValues(new Uint8Array(32)), byte => byte.toString(16).padStart(2, '0')).join('');
    localStorage.setItem(storageKey, key);
  }
  return key;
}

async function request(path, options = {}) {
  const headers = { ...(options.body ? { 'Content-Type': 'application/json' } : {}), ...(options.headers || {}) };
  if (path.startsWith('/api/saves')) headers['X-Save-Key'] = ownerKey();
  const response = await fetch(path, { ...options, headers });
  if (!response.ok) {
    let detail = '';
    try { detail = (await response.json()).message || ''; } catch (_) { /* empty response */ }
    throw new Error(detail || `요청에 실패했습니다 (HTTP ${response.status}).`);
  }
  return response.json();
}

async function refreshSaves() {
  const records = await request('/api/saves');
  saves.replaceChildren(...records.map(save => {
    const item = document.createElement('li');
    const button = document.createElement('button');
    button.textContent = `${teamsByCode.get(save.teamCode)} · ${new Date(save.createdAt).toLocaleString('ko-KR')}${save.finished ? ' · 완료' : ''}`;
    button.addEventListener('click', () => loadSave(save.id).catch(showError));
    item.append(button);
    return item;
  }));
}

async function loadSave(id) {
  const game = await request(`/api/saves/${id}`);
  currentSave = game.save;
  document.querySelector('#final-results').hidden = true;
  renderRoster(game);
  opponent.replaceChildren(...[...teamsByCode.entries()].filter(([code]) => code !== game.save.teamCode)
    .map(([code, name]) => option(code, name)));
  document.querySelector('#game-center').hidden = game.save.finished;
  status.textContent = `게임 날짜 ${game.save.gameDate}`;
  if (!game.save.finished) await loadMatchup().catch(showError);
  await loadHistory();
  await loadSeason();
}

function renderRoster(game) {
  document.querySelector('#roster-title').textContent = teamsByCode.get(game.save.teamCode);
  document.querySelector('#payroll').textContent = `선수 ${game.roster.length}명 · 연봉 ${currency.format(game.payroll)} / ${currency.format(game.salaryCap)}`;
  document.querySelector('#players').replaceChildren(...game.roster.map(player => {
    const tr = row([player.name, player.position, player.age, player.ratings.overall, player.ratings.potential,
      currency.format(player.salary), player.contractEndYear]);
    if (catalogKind === 'REAL') tr.cells[0].append(openingProfile(player.sourcePlayerId));
    return tr;
  }));
  document.querySelector('#roster').hidden = false;
}

function openingProfile(sourceId) {
  const details = document.createElement('details');
  details.className = 'offseason-rating';
  const label = document.createElement('summary'); label.textContent = '원본 정보';
  const profile = document.createElement('dl');
  details.append(label, profile);
  details.addEventListener('toggle', async () => {
    if (!details.open || profile.childElementCount) return;
    try {
      const data = await request(`/api/players/${encodeURIComponent(sourceId)}`);
      const facts = data.historical || {};
      const birth = facts.birthDate || (facts.birthYear ? `${facts.birthYear}년 · 나이 추정` : '—');
      const draftPick = facts.historicalDraftPick ? ` · ${facts.historicalDraftRound}라운드 ${facts.historicalDraftPick}번` : '';
      const fields = [['출생', birth], ['신장 · 체중', `${data.heightInches}in · ${data.weightPounds}lb`],
        ['원본 개막 계약', data.salary > 0 ? `${currency.format(data.salary)} · ${data.contractEndYear}년 만료` : '—'],
        ['NBA 데뷔 시즌', facts.nbaDebutSeasonEndYear ? seasonName(facts.nbaDebutSeasonEndYear) : '—'],
        ['실제 드래프트', facts.historicalDraftYear ? `${facts.historicalDraftYear}년${draftPick}` : '—'],
        ['개막 투웨이 소속', facts.openingTwoWayTeam ? clubName(facts.openingTwoWayTeam) : '—'],
        ['초기 능력치', facts.ratingsSource === 'BBGM_GAME_RATING' ? 'Basketball GM 게임 수치'
          : facts.ratingsSource?.startsWith('RAPTOR_') ? 'RAPTOR 경기 자료 기반 추정' : '포지션·나이·체격 기반 추정']];
      for (const [term, value] of fields) {
        const name = document.createElement('dt'); name.textContent = term;
        const item = document.createElement('dd'); item.textContent = value;
        profile.append(name, item);
      }
    } catch (error) { showError(error); }
  });
  return details;
}

async function refreshManagedRoster(id) {
  const game = await request(`/api/saves/${id}`);
  if (currentSave?.id !== id) return;
  currentSave = game.save;
  renderRoster(game);
  document.querySelector('#game-center').hidden = game.save.finished;
  if (!game.save.finished) await loadMatchup().catch(showError);
}

async function loadSeason() {
  if (!currentSave) return;
  const saveId = currentSave.id;
  const dashboard = await request(`/api/saves/${saveId}/season`);
  if (currentSave?.id !== saveId) return;
  renderSeason(dashboard);
  renderStatisticsYears(dashboard.seasonEndYear);
  const [teamSchedule] = await Promise.all([
    request(`/api/saves/${saveId}/season/schedule?team=${currentSave.teamCode}`),
    loadPlayerStats(),
    loadFrontOffice(currentSave, dashboard.gameDate),
    loadOffseason(currentSave),
    loadFinalResults(currentSave)
  ]);
  if (currentSave?.id === saveId) renderTeamSchedule(teamSchedule);
}

function renderSeason(dashboard) {
  const phaseNames = { REGULAR_SEASON: '정규시즌', PLAYOFFS: '플레이오프', COMPLETE: '시즌 종료', OFFSEASON: '오프시즌' };
  const season = `${dashboard.seasonEndYear - 1}–${String(dashboard.seasonEndYear).slice(-2)} 시즌`;
  document.querySelector('#header-season').textContent = season;
  document.querySelector('#season-status').textContent = `${season} · ${dashboard.gameDate} · ${phaseNames[dashboard.phase]}`;
  document.querySelector('#season-progress').textContent = `정규시즌 ${dashboard.regularGamesCompleted} / ${dashboard.regularGamesTotal}`;
  const next = document.querySelector('#next-game');
  next.replaceChildren();
  if (dashboard.nextTeamGame) {
    const game = dashboard.nextTeamGame;
    const description = document.createElement('strong');
    description.textContent = `다음 경기 ${game.gameDate} · ${teamsByCode.get(game.awayTeamCode)} @ ${teamsByCode.get(game.homeTeamCode)}`;
    const button = document.createElement('button'); button.textContent = '이 경기 즉시 시뮬레이션';
    button.addEventListener('click', () => simulateSeasonGame(game.id));
    next.append(description, button);
  } else {
    next.textContent = dashboard.champion ? `우승: ${teamsByCode.get(dashboard.champion)}` : '예정된 내 구단 경기가 없습니다.';
  }
  renderStandings('#east-standings', dashboard.standings.EAST);
  renderStandings('#west-standings', dashboard.standings.WEST);
  document.querySelector('#skip-playoffs').hidden = dashboard.phase !== 'PLAYOFFS';
  currentSeasonPhase = dashboard.phase;
  setSeasonButtons(seasonBusy);
  renderPlayoffs(dashboard.playoffs, dashboard.champion);
  document.querySelector('#season-dashboard').hidden = false;
  document.querySelector('#player-stat-section').hidden = false;
}

function renderStandings(selector, records) {
  document.querySelector(selector).replaceChildren(...records.map(team => row([
    team.rank, teamsByCode.get(team.teamCode), team.wins, team.losses,
    team.winPercentage.toFixed(3).replace(/^0/, ''), team.pointDifferential > 0 ? `+${team.pointDifferential}` : team.pointDifferential
  ])));
}

function renderTeamSchedule(games) {
  document.querySelector('#team-schedule').replaceChildren(...games.map(game => {
    const tr = row([game.gameDate, teamsByCode.get(game.homeTeamCode), teamsByCode.get(game.awayTeamCode),
      game.completed ? `${game.homeScore}–${game.awayScore}` : '예정']);
    const action = tr.insertCell();
    if (!game.completed) {
      const button = document.createElement('button'); button.textContent = '시뮬레이션';
      button.addEventListener('click', () => simulateSeasonGame(game.id)); action.append(button);
    }
    return tr;
  }));
}

async function advanceSeason(action) {
  const saveId = currentSave.id;
  setSeasonButtons(true);
  status.textContent = '리그 경기를 계산하고 기록을 저장하는 중입니다.';
  try {
    const dashboard = await request(`/api/saves/${saveId}/season/advance`, {
      method: 'POST', body: JSON.stringify({ action })
    });
    if (currentSave?.id !== saveId) return;
    await refreshManagedRoster(saveId);
    await loadSeason();
    status.textContent = `시즌 날짜가 ${dashboard.gameDate}까지 진행됐습니다.`;
  } catch (error) { showError(error); }
  finally { setSeasonButtons(false); }
}

async function simulateSeasonGame(gameId) {
  const saveId = currentSave.id;
  setSeasonButtons(true);
  try {
    await request(`/api/saves/${saveId}/season/games/${gameId}/simulate`, { method: 'POST' });
    if (currentSave?.id !== saveId) return;
    await refreshManagedRoster(saveId);
    await loadSeason();
    status.textContent = '경기 결과와 선수 기록을 저장했습니다.';
  } catch (error) { showError(error); }
  finally { setSeasonButtons(false); }
}

function setSeasonButtons(disabled) {
  seasonBusy = disabled;
  document.querySelectorAll('[data-advance], #skip-playoffs, #next-game button, #team-schedule button').forEach(button => {
    const calendarAction = ['ONE_DAY', 'ONE_WEEK', 'ONE_MONTH'].includes(button.dataset.advance);
    const offCalendar = currentSeasonPhase === 'COMPLETE' || currentSeasonPhase === 'OFFSEASON';
    button.disabled = disabled || currentSave?.finished || offCalendar && !calendarAction;
  });
  document.querySelector('#front-office').inert = disabled;
  document.querySelector('#offseason-console').inert = disabled;
}

document.querySelectorAll('[data-advance]').forEach(button => button.addEventListener('click', () => advanceSeason(button.dataset.advance)));
document.querySelector('#skip-playoffs').addEventListener('click', async () => {
  const saveId = currentSave.id;
  setSeasonButtons(true);
  try {
    const dashboard = await request(`/api/saves/${saveId}/season/playoffs/skip`, { method: 'POST' });
    if (currentSave?.id !== saveId) return;
    await refreshManagedRoster(saveId);
    await loadSeason();
    if (currentSave.finished) await Promise.all([refreshSaves(), loadHistory()]);
    status.textContent = `${teamsByCode.get(dashboard.champion)} 우승으로 시즌이 종료됐습니다.`;
  } catch (error) { showError(error); }
  finally { setSeasonButtons(false); }
});

async function loadPlayerStats() {
  if (!currentSave) return;
  const stage = document.querySelector('#stat-stage').value;
  const sort = document.querySelector('#stat-sort').value;
  const search = document.querySelector('#stat-search').value;
  const year = document.querySelector('#stat-year').value;
  const records = await request(`/api/saves/${currentSave.id}/season/player-stats?type=${stage}&sort=${sort}&year=${year}&search=${encodeURIComponent(search)}`);
  document.querySelector('#season-player-stats').replaceChildren(...records.slice(0, 100).map(player => row([
    player.rank, player.name, player.teamCode, player.games, player.minutesPerGame.toFixed(1),
    player.pointsPerGame.toFixed(1), player.reboundsPerGame.toFixed(1), player.assistsPerGame.toFixed(1),
    player.stealsPerGame.toFixed(1), player.blocksPerGame.toFixed(1), percentage(player.fieldGoalPercentage),
    percentage(player.threePointPercentage), percentage(player.freeThrowPercentage)
  ])));
}

function percentage(value) { return `${(value * 100).toFixed(1)}%`; }
function renderStatisticsYears(latest) {
  const select = document.querySelector('#stat-year');
  const chosen = select.value;
  const previousLatest = select.lastElementChild?.value;
  select.replaceChildren(...Array.from({length: latest - 2018}, (_, index) => {
    const year = 2019 + index;
    return option(year, `${year - 1}–${String(year).slice(-2)}`);
  }));
  select.value = chosen && chosen !== previousLatest && Number(chosen) <= latest ? chosen : latest;
}
document.querySelector('#stat-year').addEventListener('change', () => loadPlayerStats().catch(showError));
document.querySelector('#stat-stage').addEventListener('change', () => loadPlayerStats().catch(showError));
document.querySelector('#stat-sort').addEventListener('change', () => loadPlayerStats().catch(showError));
document.querySelector('#stat-search').addEventListener('change', () => loadPlayerStats().catch(showError));

function renderPlayoffs(series, champion) {
  const section = document.querySelector('#playoff-section');
  section.hidden = series.length === 0;
  document.querySelector('#champion').textContent = champion ? `우승 ${teamsByCode.get(champion)}` : '';
  const roundNames = { FIRST_ROUND: '1라운드', SECOND_ROUND: '2라운드', CONFERENCE_FINAL: '컨퍼런스 결승', NBA_FINAL: 'NBA 파이널' };
  document.querySelector('#playoff-bracket').replaceChildren(...series.map(item => {
    const card = document.createElement('article'); card.className = 'series-card';
    const heading = document.createElement('small'); heading.textContent = `${item.conference} · ${roundNames[item.round]} · ${item.winsRequired}선승`;
    const score = document.createElement('strong');
    score.textContent = `(${item.higherSeed}) ${teamsByCode.get(item.higherSeedTeam)} ${item.higherSeedWins} – ${item.lowerSeedWins} ${teamsByCode.get(item.lowerSeedTeam)} (${item.lowerSeed})`;
    card.append(heading, score);
    if (!item.complete) {
      const button = document.createElement('button'); button.textContent = '시리즈 스킵';
      button.addEventListener('click', async () => {
        const saveId = currentSave.id;
        try {
          await request(`/api/saves/${saveId}/season/playoffs/series/${item.id}/skip`, { method: 'POST' });
          if (currentSave?.id !== saveId) return;
          await refreshManagedRoster(saveId);
          await loadSeason();
        } catch (error) { showError(error); }
      });
      card.append(button);
    }
    return card;
  }));
}

async function loadMatchup() {
  if (!currentSave || !opponent.value) return;
  currentMatchup = await request(`/api/saves/${currentSave.id}/matchup?opponent=${encodeURIComponent(opponent.value)}`);
  document.querySelector('#home-name').textContent = teamsByCode.get(currentMatchup.homeTeamCode);
  document.querySelector('#away-name').textContent = teamsByCode.get(currentMatchup.awayTeamCode);
  renderLineup(currentMatchup.homeRoster);
  renderTactics(currentMatchup);
}

function renderLineup(players) {
  document.querySelector('#lineup-players').replaceChildren(...players
    .sort((a, b) => Number(b.starter) - Number(a.starter) || b.rotationMinutes - a.rotationMinutes)
    .map(player => {
      const tr = document.createElement('tr');
      tr.dataset.playerId = player.id;
      const starterCell = tr.insertCell();
      const starter = document.createElement('input');
      starter.type = 'checkbox'; starter.className = 'starter'; starter.checked = player.starter;
      starterCell.append(starter);
      for (const value of [player.name, player.position, player.ratings.overall]) tr.insertCell().textContent = value;
      const minuteCell = tr.insertCell();
      const minutes = document.createElement('input');
      minutes.type = 'number'; minutes.className = 'minutes'; minutes.min = 0; minutes.max = 48;
      minutes.value = player.rotationMinutes;
      minuteCell.append(minutes);
      return tr;
    }));
  updateMinutes();
}

function renderTactics(matchup) {
  document.querySelector('#offense').value = matchup.homeTactic.offenseStyle;
  document.querySelector('#defense').value = matchup.homeTactic.defenseStyle;
  document.querySelector('#pace').value = matchup.homeTactic.paceStyle;
  document.querySelector('#featured').replaceChildren(...matchup.homeRoster.map(player => option(player.id, player.name)));
  document.querySelector('#featured').value = matchup.homeTactic.featuredPlayerId || matchup.homeRoster[0].id;
  toggleFeatured();
  const away = matchup.awayTactic;
  const paceLabel = away.paceStyle === 'FAST' ? '빠른 공격' : away.paceStyle === 'SLOW' ? '느린 공격' : '보통';
  document.querySelector('#away-plan').textContent = `상대 자동 전술: ${labels[away.offenseStyle]} · ${labels[away.defenseStyle]} · ${paceLabel}`;
}

function updateMinutes() {
  const minutes = [...document.querySelectorAll('.minutes')].reduce((total, input) => total + Number(input.value), 0);
  const starters = [...document.querySelectorAll('.starter')].filter(input => input.checked).length;
  const total = document.querySelector('#minute-total');
  total.textContent = `${minutes} / 240분 · 선발 ${starters}명`;
  total.classList.toggle('invalid', minutes !== 240 || starters !== 5);
}

function toggleFeatured() {
  document.querySelector('#featured').disabled = document.querySelector('#offense').value !== 'FEATURED';
}

document.querySelector('#lineup-form').addEventListener('input', updateMinutes);
document.querySelector('#lineup-form').addEventListener('submit', async event => {
  event.preventDefault();
  try {
    const rotation = [...document.querySelectorAll('#lineup-players tr')].map(tr => ({
      playerId: Number(tr.dataset.playerId), starter: tr.querySelector('.starter').checked,
      minutes: Number(tr.querySelector('.minutes').value)
    }));
    currentMatchup = await request(`/api/saves/${currentSave.id}/lineup`, {
      method: 'PUT', body: JSON.stringify({ opponentTeamCode: opponent.value, rotation })
    });
    renderLineup(currentMatchup.homeRoster);
    status.textContent = '선발과 출전 시간을 저장했습니다.';
  } catch (error) { showError(error); }
});

document.querySelector('#offense').addEventListener('change', toggleFeatured);
document.querySelector('#tactic-form').addEventListener('submit', async event => {
  event.preventDefault();
  try {
    await request(`/api/saves/${currentSave.id}/tactic`, { method: 'PUT', body: JSON.stringify({
      offenseStyle: document.querySelector('#offense').value,
      defenseStyle: document.querySelector('#defense').value,
      paceStyle: document.querySelector('#pace').value,
      featuredPlayerId: Number(document.querySelector('#featured').value)
    }) });
    status.textContent = '경기 전 전술을 저장했습니다.';
  } catch (error) { showError(error); }
});

opponent.addEventListener('change', () => loadMatchup().catch(showError));
document.querySelector('#play-game').addEventListener('click', () => simulate(false));
document.querySelector('#skip-game').addEventListener('click', () => simulate(true));

async function simulate(skipped) {
  const buttons = [document.querySelector('#play-game'), document.querySelector('#skip-game')];
  buttons.forEach(button => { button.disabled = true; });
  status.textContent = skipped ? '경기 전체를 계산하는 중입니다.' : '공격권 단위로 경기를 계산하는 중입니다.';
  try {
    const result = await request(`/api/saves/${currentSave.id}/matches`, {
      method: 'POST', body: JSON.stringify({ opponentTeamCode: opponent.value })
    });
    renderResult(result);
    await loadHistory();
    status.textContent = '경기가 완료되어 팀·선수 기록을 저장했습니다.';
  } catch (error) { showError(error); }
  finally { buttons.forEach(button => { button.disabled = false; }); }
}

function renderResult(result) {
  const match = result.match;
  const homeName = teamsByCode.get(match.homeTeamCode);
  const awayName = teamsByCode.get(match.awayTeamCode);
  document.querySelector('#final-score').textContent = `${homeName} ${match.homeScore} – ${match.awayScore} ${awayName}${match.overtimeCount ? ` (${match.overtimeCount}차 연장)` : ''}`;
  const periodNames = result.homePeriodScores.map((_, index) => index < 4 ? `${index + 1}Q` : `${index - 3}OT`);
  document.querySelector('#period-head').replaceChildren(row(['구단', ...periodNames, '합계'], 'th'));
  document.querySelector('#period-body').replaceChildren(
    row([homeName, ...result.homePeriodScores, match.homeScore]),
    row([awayName, ...result.awayPeriodScores, match.awayScore])
  );
  const boxScores = document.querySelector('#box-scores');
  boxScores.replaceChildren(...[match.homeTeamCode, match.awayTeamCode].map(code => boxScore(code, result.boxScore)));
  document.querySelector('#result').hidden = false;
  document.querySelector('#result').scrollIntoView({ behavior: 'smooth' });
}

function boxScore(teamCode, stats) {
  const container = document.createElement('div');
  const heading = document.createElement('h3'); heading.textContent = teamsByCode.get(teamCode);
  const wrap = document.createElement('div'); wrap.className = 'table-wrap';
  const table = document.createElement('table');
  const thead = document.createElement('thead');
  thead.append(row(['선수', '선발', '분', '득점', '리바운드', '도움', '스틸', '블록', '턴오버', '파울', '야투', '3점', '자유투'], 'th'));
  const tbody = document.createElement('tbody');
  tbody.replaceChildren(...stats.filter(stat => stat.teamCode === teamCode).map(stat => row([
    stat.name, stat.starter ? '●' : '', stat.secondsPlayed / 60, stat.points, stat.rebounds, stat.assists,
    stat.steals, stat.blocks, stat.turnovers, stat.fouls,
    `${stat.fieldGoalsMade}-${stat.fieldGoalsAttempted}`, `${stat.threePointersMade}-${stat.threePointersAttempted}`,
    `${stat.freeThrowsMade}-${stat.freeThrowsAttempted}`
  ])));
  table.append(thead, tbody); wrap.append(table); container.append(heading, wrap); return container;
}

async function loadHistory() {
  if (!currentSave) return;
  const records = await request(`/api/saves/${currentSave.id}/matches`);
  document.querySelector('#matches').replaceChildren(...records.map(match => {
    const item = document.createElement('li');
    const button = document.createElement('button');
    button.className = 'history-button';
    button.textContent = `${match.gameDate} · ${teamsByCode.get(match.homeTeamCode)} ${match.homeScore}–${match.awayScore} ${teamsByCode.get(match.awayTeamCode)}`;
    button.addEventListener('click', async () => renderResult(await request(`/api/saves/${currentSave.id}/matches/${match.id}`)));
    item.append(button); return item;
  }));
  document.querySelector('#history').hidden = records.length === 0;
}

function row(values, cellName = 'td') {
  const tr = document.createElement('tr');
  for (const value of values) {
    const cell = document.createElement(cellName); cell.textContent = value; tr.append(cell);
  }
  return tr;
}

function option(value, label) {
  const item = document.createElement('option'); item.value = value; item.textContent = label; return item;
}

function showError(error) { status.textContent = error.message; }

newGame.addEventListener('click', async () => {
  newGame.disabled = true;
  try {
    const save = await request('/api/saves', { method: 'POST' });
    await refreshSaves(); await loadSave(save.id);
  } catch (error) { showError(error); }
  finally { newGame.disabled = false; }
});

async function initialize() {
  const [teams, catalog] = await Promise.all([request('/api/teams'), request('/api/catalog')]);
  for (const team of teams) {
    teamsByCode.set(team.code, team.name);
    const item = document.createElement('li'); item.textContent = team.name;
    document.getElementById(team.conference).append(item);
  }
  await refreshSaves();
  catalogKind = catalog.dataKind;
  const marker = document.querySelector('#catalog-kind');
  marker.hidden = !catalog.ready;
  marker.textContent = { FICTIONAL: '가상 선수 카탈로그', REAL: '실제 선수 카탈로그 · 능력치는 게임용 수치' }[catalogKind]
    || '개막 선수 카탈로그';
  newGame.disabled = !catalog.ready;
  status.textContent = catalog.ready ? '저장된 게임을 선택하거나 새 구단을 배정받으세요.'
    : '개막 선수 데이터를 가져온 뒤 새 게임을 시작할 수 있습니다.';
}

initialize().catch(showError);
