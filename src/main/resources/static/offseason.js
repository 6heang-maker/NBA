const summer = { save: null, year: null, dashboard: null, revision: 0, development: [] };
let draftCandidates;
const offseasonElement = id => document.getElementById(id);
const offseasonStages = { IN_SEASON: '시즌 진행 중', READY_TO_BEGIN: '파이널 완료 · 오프시즌 시작 가능',
  PRE_DRAFT: '오프시즌 · 로터리 대기', DRAFT: '드래프트 진행 중', MARKET: '오프시즌 시장 및 개막 준비',
  FINAL_SEASON: '마지막 지원 시즌 종료' };
const rookieStatus = { UNSIGNED: '계약권 보유', SIGNED: '계약 완료', RENOUNCED: '계약권 포기' };
const ratingLabels = { inside: '골밑슛', midrange: '미드레인지', threePoint: '3점슛', freeThrow: '자유투',
  passing: '패스', dribbling: '드리블', defense: '수비', rebounding: '리바운드', speed: '속도',
  offensiveIq: '공격 지능', defensiveIq: '수비 지능' };

function offseasonRequest(saveId, path = '', method = 'GET', body) {
  return request(`/api/saves/${saveId}/offseason${path}`, {
    method, body: body === undefined ? undefined : JSON.stringify(body)
  });
}

async function loadOffseason(save) {
  if (summer.save?.id !== save.id) {
    summer.year = null;
    summer.development = [];
    offseasonElement('offseason-feedback').hidden = true;
  }
  summer.save = save;
  const serial = ++summer.revision;
  const dashboard = await offseasonRequest(save.id);
  if (summer.revision !== serial) return;
  summer.dashboard = dashboard;
  const years = dashboard.history.map(record => record.completedYear);
  if (!years.includes(summer.year)) summer.year = years[0] || null;
  const year = summer.year;
  offseasonElement('offseason-console').hidden = false;
  offseasonElement('offseason-status').textContent = `${dashboard.gameDate} · ${offseasonStages[dashboard.stage]}`;
  const chooseYear = offseasonElement('offseason-year');
  chooseYear.replaceChildren(...years.map(value => option(value, `${value}년`)));
  if (year) chooseYear.value = year;
  offseasonElement('offseason-year-label').hidden = years.length < 2;
  const live = dashboard.active?.completedYear === year;
  const inDraft = live && dashboard.stage === 'DRAFT';
  const inMarket = live && dashboard.stage === 'MARKET';
  offseasonElement('offseason-begin').hidden = dashboard.stage !== 'READY_TO_BEGIN';
  offseasonElement('draft-lottery').hidden = !live || dashboard.stage !== 'PRE_DRAFT';
  offseasonElement('draft-to-user').hidden = !inDraft;
  offseasonElement('draft-auto').hidden = !inDraft;
  offseasonElement('offseason-prepare').hidden = !inMarket;
  offseasonElement('offseason-assist-label').hidden = !inMarket;
  offseasonElement('offseason-open').hidden = !inMarket;
  offseasonElement('offseason-open').disabled = !dashboard.canStart;
  offseasonElement('offseason-record').hidden = year === null;
  if (year === null) return;
  const season = dashboard.history.find(record => record.completedYear === year);
  const target = season.nextSeasonOpenedOn || (live ? dashboard.plannedOpening : '');
  offseasonElement('offseason-champion').textContent = `${year}년 우승 ${clubName(season.championTeam)} · 파이널 종료 ${season.finalsEndedOn}`
    + (target ? ` · 다음 개막 ${target}` : '');
  offseasonElement('readiness-panel').hidden = !live;
  if (live) renderReadiness(dashboard.clubs);
  offseasonElement('entrants-panel').hidden = !season.draftEndedOn;
  const [board, entrants, development] = await Promise.all([
    offseasonRequest(save.id, `/draft?year=${year}`),
    season.draftEndedOn ? offseasonRequest(save.id, `/entrants?year=${year}`) : null,
    offseasonElement('development-panel').open ? offseasonRequest(save.id, `/development?year=${year}`) : null
  ]);
  if (summer.revision !== serial) return;
  renderDraft(board, inDraft, save, !save.finished && (!live || inMarket));
  if (entrants) renderEntrants(entrants);
  if (development) {
    summer.development = development;
    renderDevelopment();
  }
}

function renderDraft(board, inDraft, save, manageRights) {
  const next = board.nextPick;
  const myTurn = inDraft && next?.ownerTeam === save.teamCode;
  offseasonElement('draft-current').textContent = next
    ? `${next.round}라운드 ${next.number}번 · ${clubName(next.ownerTeam)} 지명 차례${myTurn ? ' (내 구단)' : ''}`
    : board.draftEndedOn ? `지명 완료 · ${board.results.length} / 60명` : `드래프트 예정일 ${board.draftDay}`;
  offseasonElement('draft-continue-label').hidden = !myTurn;
  offseasonElement('draft-prospects-panel').hidden = Boolean(board.draftEndedOn);
  draftCandidates = { rows: board.prospects, pickId: myTurn ? next.id : null };
  renderDraftCandidates();
  const byNumber = new Map(board.results.map(result => [result.number, result]));
  offseasonElement('draft-order').replaceChildren(...board.order.map(pick => {
    const result = byNumber.get(pick.number);
    const tr = row([pick.number ?? '—', pick.round, pick.originalTeam, pick.ownerTeam, result?.player.name ?? '—',
      result ? rookieStatus[result.status] : '—', result ? `${currency.format(result.annualSalary)} · ${result.years}년` : '—']);
    tr.classList.toggle('current-pick', pick.id === next?.id);
    const actions = tr.insertCell();
    if (result?.status === 'UNSIGNED' && result.team === save.teamCode && manageRights) {
      actions.className = 'market-row-actions';
      actions.append(marketButton('신인 계약', () => offseasonAction(`/rights/${result.id}/sign`)),
        marketButton('포기', () => {
          if (window.confirm(`${result.player.name} 선수의 계약권을 포기하고 FA로 전환할까요?`)) {
            offseasonAction(`/rights/${result.id}/renounce`);
          }
        }));
    }
    return tr;
  }));
}

function renderDraftCandidates() {
  if (!draftCandidates) return;
  const { rows, pickId } = draftCandidates;
  const query = offseasonElement('draft-search').value.trim().toLowerCase();
  const sort = offseasonElement('draft-sort').value;
  const evidence = { NBA_DRAFTED: '실제 지명 이력', COMBINE_AND_DEBUT: '컴바인·다음 시즌 출전',
    COMBINE_ENTRY_UNCONFIRMED: '컴바인 참가 · 최종 자격 미확인' };
  const filtered = rows.filter(({player}) => `${player.name} ${player.position}`.toLowerCase().includes(query))
    .sort((a, b) => (sort === 'rank' ? 0 : b.player.ratings[sort] - a.player.ratings[sort]) || a.projectedPick - b.projectedPick);
  offseasonElement('draft-prospects').replaceChildren(...(filtered.length ? filtered.map(({player, projectedPick}) => {
    const tr = row([projectedPick, player.name, player.position, player.age, player.ratings.overall, player.ratings.potential,
      evidence[player.historical?.draftBasis] || '—']);
    tr.insertCell().append(ratingDetail(player.ratings));
    if (pickId) tr.insertCell().append(marketButton('지명', () => offseasonAction('/draft/pick', {
      pickId, sourcePlayerId: player.id, autoContinue: offseasonElement('draft-continue').checked
    })));
    else tr.insertCell().textContent = '—';
    return tr;
  }) : [emptyRow(9, '검색 조건에 맞는 후보가 없습니다.')]));
}

offseasonElement('draft-search').addEventListener('input', renderDraftCandidates);
offseasonElement('draft-sort').addEventListener('change', renderDraftCandidates);

function ratingDetail(current, previous) {
  const details = document.createElement('details');
  details.className = 'offseason-rating';
  const summary = document.createElement('summary');
  summary.textContent = '보기';
  const list = document.createElement('dl');
  for (const [key, label] of Object.entries(ratingLabels)) {
    const term = document.createElement('dt'); term.textContent = label;
    const value = document.createElement('dd'); value.textContent = previous ? `${previous[key]} → ${current[key]}` : current[key];
    list.append(term, value);
  }
  details.append(summary, list);
  return details;
}

function renderReadiness(clubs) {
  const ready = clubs.filter(club => club.ready).length;
  offseasonElement('offseason-readiness-summary').textContent = `${ready} / ${clubs.length}개 구단 준비 완료`
    + (ready < clubs.length ? ' · 부족한 자리는 FA 또는 신인 계약으로, 초과 연봉은 방출·트레이드·제안 취소로 조정하세요.' : '');
  offseasonElement('offseason-readiness').replaceChildren(...clubs.map(({teamCode, budget, ready, issues}) => {
    const tr = row([clubName(teamCode), budget.rosterSize, currency.format(budget.payroll),
      currency.format(budget.reservedSalary), currency.format(budget.capRoom), ready ? '준비 완료' : issues.join(' ')]);
    tr.classList.toggle('club-blocked', !ready);
    return tr;
  }));
}

function renderEntrants({undrafted, debut}) {
  offseasonElement('entrants-label').textContent = `미지명 FA ${undrafted.length}명 · 신규 진입 ${debut.length}명`;
  const rows = [];
  for (const [kind, players] of [['미지명', undrafted], ['신규 진입', debut]]) {
    rows.push(...players.map(player => row([kind, player.name, player.position, player.ratings.overall,
      player.ratings.potential, player.teamCode ? clubName(player.teamCode) : '미소속'])));
  }
  offseasonElement('offseason-entrants').replaceChildren(...rows);
}

function renderDevelopment() {
  const mode = offseasonElement('development-filter').value;
  const query = offseasonElement('development-search').value.trim().toLowerCase();
  const rows = summer.development.filter(change => (mode === 'all' || change[mode])
    && change.name.toLowerCase().includes(query)).map(change => {
    const contract = change.retired ? '은퇴 · 계약 종료' : change.contractExpired ? '만료 · FA'
      : change.extensionApplied ? `연장 · ${currency.format(change.newSalary)} · ${change.newContractEndYear}년` : '유지';
    const tr = row([change.name, change.previousTeam ?? '—', `${change.oldAge} → ${change.age}`,
      `${change.oldRatings.overall} → ${change.newRatings.overall}`,
      `${change.oldRatings.potential} → ${change.newRatings.potential}`, (change.regularSeconds / 60).toFixed(0),
      change.regularPoints, contract]);
    tr.insertCell().append(ratingDetail(change.newRatings, change.oldRatings));
    return tr;
  });
  offseasonElement('offseason-development').replaceChildren(...(rows.length ? rows : [emptyRow(9, '해당 기록이 없습니다.')]));
}

function offseasonMessage(message, error = false) {
  const node = offseasonElement('offseason-feedback');
  node.textContent = message;
  node.classList.toggle('market-error', error);
  node.hidden = false;
}

async function offseasonAction(path, body) {
  if (!summer.save || currentSave?.id !== summer.save.id || !beginSaveAction('season')) return;
  const saveId = summer.save.id;
  offseasonMessage('처리 중입니다.');
  try {
    const result = await offseasonRequest(saveId, path, 'POST', body);
    if (currentSave?.id !== saveId) return;
    if (!path) summer.year = result.seasonEndYear;
    await refreshManagedRoster(saveId);
    await loadSeason();
    if (path === '/start-next') {
      offseasonMessage(result.stage === 'IN_SEASON' ? `${result.gameDate}에 새 시즌을 개막했습니다.` : '구단별 개막 요건을 확인하세요.',
        result.stage !== 'IN_SEASON');
    } else if (path.startsWith('/prepare')) {
      offseasonMessage(result.canStart ? '개막 준비를 완료했습니다.' : '자동 영입을 처리했습니다. 남은 개막 요건을 확인하세요.');
    } else {
      offseasonMessage('저장했습니다.');
    }
  } catch (error) {
    offseasonMessage(error.message, true);
  } finally {
    finishSaveAction();
  }
}

offseasonElement('offseason-begin').addEventListener('click', () => offseasonAction(''));
offseasonElement('draft-lottery').addEventListener('click', () => offseasonAction('/lottery'));
offseasonElement('draft-to-user').addEventListener('click', () => offseasonAction('/draft/advance', { mode: 'TO_USER' }));
offseasonElement('draft-auto').addEventListener('click', () => offseasonAction('/draft/advance', { mode: 'ALL' }));
offseasonElement('offseason-prepare').addEventListener('click', () =>
  offseasonAction('/prepare?includeUser=' + offseasonElement('offseason-assist').checked));
offseasonElement('offseason-open').addEventListener('click', () => offseasonAction('/start-next'));
offseasonElement('offseason-year').addEventListener('change', event => {
  summer.year = Number(event.target.value);
  loadOffseason(summer.save).catch(error => offseasonMessage(error.message, true));
});
offseasonElement('development-panel').addEventListener('toggle', async event => {
  if (!event.target.open || !summer.year) return;
  const saveId = summer.save.id;
  const year = summer.year;
  try {
    const records = await offseasonRequest(saveId, `/development?year=${year}`);
    if (summer.save.id !== saveId || year !== summer.year) return;
    summer.development = records;
    renderDevelopment();
  } catch (error) { offseasonMessage(error.message, true); }
});
offseasonElement('development-filter').addEventListener('change', renderDevelopment);
offseasonElement('development-search').addEventListener('input', renderDevelopment);
