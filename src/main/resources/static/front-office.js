const office = { save: null, tab: 'finances', revision: 0, options: null, activity: [], contract: null, busy: false };
const officeTabs = [...document.querySelectorAll('[data-market-tab]')];
const marketElement = id => document.getElementById(id);
const clubName = code => teamsByCode.get(code) || code;
const directionLabel = { CONTEND: '우승 경쟁', BALANCED: '균형 운영', REBUILD: '리빌딩' };
const offerLabel = { ACTIVE: '제안 중', CANCELLED: '취소', WON: '계약 성립', LOST: '미선택', REJECTED: '조건 미충족' };
const activityLabel = { TRADE: '내 구단 트레이드', AUTO: '컴퓨터 트레이드', RELEASE: '방출', SIGNING: 'FA 영입', RENEWAL: '재계약' };

function marketRequest(saveId, path, method = 'GET', data) {
  return request(`/api/saves/${saveId}/market${path}`, {
    method, body: data === undefined ? undefined : JSON.stringify(data)
  });
}

async function loadFrontOffice(save, date) {
  if (office.save?.id !== save.id) {
    office.save = save;
    office.tab = 'finances';
    office.options = null;
    clearMarketMessage();
    marketElement('market-contract-dialog').close();
    marketElement('trade-partner').replaceChildren(...[...teamsByCode.entries()]
      .filter(([code]) => code !== save.teamCode).map(([code, name]) => option(code, name)));
    marketElement('fa-search').value = '';
    marketElement('fa-position').value = '';
  }
  office.save = save;
  marketElement('front-office').hidden = false;
  marketElement('market-date').textContent = date;
  showOfficeTab();
  await refreshOffice();
}

function showOfficeTab() {
  for (const button of officeTabs) {
    const active = button.dataset.marketTab === office.tab;
    button.setAttribute('aria-pressed', active);
    marketElement(button.getAttribute('aria-controls')).hidden = !active;
  }
}

async function refreshOffice() {
  if (!office.save) return;
  const revision = ++office.revision;
  const saveId = office.save.id;
  switch (office.tab) {
    case 'finances': {
      const finance = await marketRequest(saveId, '/finances');
      if (revision === office.revision) renderFinances(finance, saveId);
      break;
    }
    case 'trade': {
      const partner = marketElement('trade-partner').value;
      office.options = null;
      marketElement('trade-assets').replaceChildren();
      marketElement('trade-projection').replaceChildren();
      marketElement('trade-issues').replaceChildren();
      updateTradeButtons();
      const available = await marketRequest(saveId, `/trade-options?partner=${encodeURIComponent(partner)}`);
      if (revision === office.revision) renderTrade(available);
      break;
    }
    case 'fa': {
      const query = new URLSearchParams({
        position: marketElement('fa-position').value,
        sort: marketElement('fa-sort').value,
        search: marketElement('fa-search').value.trim()
      });
      const board = await marketRequest(saveId, '/free-agents?' + query);
      if (revision === office.revision) renderFreeAgents(board, saveId);
      break;
    }
    case 'history': {
      const [trades, contracts] = await Promise.all([
        marketRequest(saveId, '/trades'), marketRequest(saveId, '/contracts')
      ]);
      if (revision === office.revision) renderActivity(trades, contracts);
      break;
    }
  }
}

function marketMessage(message, error = false) {
  const target = marketElement('market-feedback');
  target.textContent = message;
  target.classList.toggle('market-error', error);
  target.hidden = false;
}

function clearMarketMessage() {
  marketElement('market-feedback').hidden = true;
}

function marketError(error) { marketMessage(error.message, true); }

function marketButton(text, handler, secondary = true) {
  const button = document.createElement('button');
  button.type = 'button';
  button.textContent = text;
  if (secondary) button.className = 'secondary';
  button.addEventListener('click', handler);
  return button;
}

function emptyRow(columns, message) {
  const tr = row([message]);
  tr.cells[0].colSpan = columns;
  return tr;
}

function metric(label, value) {
  const item = document.createElement('div');
  const term = document.createElement('span'); term.textContent = label;
  const amount = document.createElement('strong'); amount.textContent = value;
  item.append(term, amount);
  return item;
}

function renderFinances(finance, saveId) {
  const controlled = finance.teams.find(team => team.teamCode === finance.controlledTeam);
  const budget = controlled.budget;
  marketElement('market-cap-cards').replaceChildren(
    metric('현재 연봉', currency.format(budget.payroll)), metric('샐러리캡', currency.format(budget.salaryCap)),
    metric('FA 예약 연봉', currency.format(budget.reservedSalary)), metric('남은 샐러리캡', currency.format(budget.capRoom)),
    metric('선수단 및 예약', `${budget.rosterSize}명 + ${budget.reservedSlots}자리`)
  );
  marketElement('market-future-budgets').replaceChildren(...controlled.future.map(year =>
    row([year.seasonEndYear, currency.format(year.committedPayroll), currency.format(year.capRoom)])));
  marketElement('market-league-budgets').replaceChildren(...finance.teams.map(({ teamCode, budget: club }) =>
    row([clubName(teamCode), currency.format(club.payroll), currency.format(club.salaryCap),
      currency.format(club.reservedSalary), currency.format(club.capRoom), `${club.rosterSize} / ${club.reservedSlots}`])));
  marketElement('owned-picks').replaceChildren(...(finance.ownedPicks.length
    ? finance.ownedPicks.map(pick => row([pick.year, pick.round, clubName(pick.originalTeam), pick.number ?? '미정']))
    : [emptyRow(4, '보유한 지명권이 없습니다.')]));
  marketElement('market-contracts').replaceChildren(...finance.roster.map(entry => {
    const player = entry.player;
    const extension = player.extension;
    const evidence = { VERIFIED: '확인', GAME_ESTIMATE: '추정' };
    const opening = player.openingSalaryBasis || player.openingEndBasis
      ? `연봉 ${evidence[player.openingSalaryBasis] || '—'} · 만료 ${evidence[player.openingEndBasis] || '—'}` : '—';
    const tr = row([player.name, player.position, currency.format(player.salary), player.originalSalary ? currency.format(player.originalSalary) : '—',
      opening, player.contractEndYear, entry.remainingYears, extension
        ? `${extension.startYear}–${extension.endYear} · ${currency.format(extension.annualSalary)}/년` : '—']);
    const actions = tr.insertCell(); actions.className = 'market-row-actions';
    if (!office.save.finished && entry.remainingYears === 1 && !extension) {
      actions.append(marketButton('재계약', () => openContract({
        saveId, playerId: player.id, mode: 'renew', name: player.name, minimum: entry.minimumRenewalSalary,
        maximum: controlled.future[0].capRoom, futureRooms: controlled.future.map(year => year.capRoom),
        salary: entry.minimumRenewalSalary, years: 1
      })));
    }
    if (!office.save.finished) actions.append(marketButton('방출', () => releasePlayer(saveId, player)));
    return tr;
  }));
}

async function releasePlayer(saveId, player) {
  if (office.busy || !window.confirm(`${player.name} 선수를 방출하고 계약을 종료할까요?`)) return;
  office.busy = true;
  try {
    await marketRequest(saveId, `/roster/${player.id}/release`, 'POST');
    if (office.save?.id === saveId) {
      await refreshManagedRoster(saveId);
      await refreshOffice();
      marketMessage(`${player.name} 선수가 FA 시장으로 이동했습니다.`);
    }
  } catch (error) { marketError(error); }
  finally { office.busy = false; }
}

function renderTrade(options) {
  office.options = options;
  marketElement('trade-deadline').textContent = options.offseason
    ? `오프시즌 거래 가능 · 다음 시즌 마감일 ${options.tradeDeadline}`
    : `마감일 ${options.tradeDeadline} (당일 포함) · ${options.open ? '거래 가능' : '거래 기간 종료'}`;
  marketElement('trade-assets').replaceChildren(
    tradeClub(options.controlled, 'outgoing'), tradeClub(options.partner, 'incoming')
  );
  showTradeProjection();
  updateTradeButtons();
}

function tradeClub(club, side) {
  const panel = document.createElement('div'); panel.className = 'trade-club';
  const heading = document.createElement('h3');
  heading.textContent = `${clubName(club.teamCode)} · ${directionLabel[club.direction]}`;
  const players = document.createElement('details'); players.open = true;
  const playerLabel = document.createElement('summary'); playerLabel.textContent = `선수 ${club.players.length}명`;
  players.append(playerLabel, ...club.players.map(asset => tradeChoice(side, 'playerIds', asset.player.id,
    `${asset.player.name} · ${asset.player.position} · ${asset.player.age}세 · 종합 ${asset.player.ratings.overall} / 잠재력 ${asset.player.ratings.potential} · ${currency.format(asset.player.salary)} · ${asset.player.contractEndYear}년 만료`,
    asset.ownerValue, asset.partnerValue, false)));
  const picks = document.createElement('details'); picks.open = true;
  const pickLabel = document.createElement('summary'); pickLabel.textContent = `지명권 ${club.picks.length}개`;
  picks.append(pickLabel, ...club.picks.map(pick => tradeChoice(side, 'pickIds', pick.id,
    `${pick.draftYear}년 ${pick.draftRound}R · 원소유 ${pick.originalTeam} · 예상 ${pick.projectedPick}순위`,
    pick.ownerValue, pick.partnerValue, pick.unavailable)));
  panel.append(heading, players, picks);
  return panel;
}

function tradeChoice(side, kind, id, description, ownerScore, partnerScore, unavailable) {
  const label = document.createElement('label'); label.className = 'trade-choice';
  const input = document.createElement('input'); input.type = 'checkbox';
  input.dataset.side = side; input.dataset.kind = kind; input.value = id;
  input.disabled = unavailable || !office.options.open;
  const text = document.createElement('span'); text.textContent = description;
  const values = document.createElement('small');
  values.textContent = unavailable ? '거래 불가' : `소유 구단 ${ownerScore.toFixed(1)} · 상대 ${partnerScore.toFixed(1)}`;
  label.append(input, text, values);
  return label;
}

function tradeSelection() {
  const outgoing = { playerIds: [], pickIds: [] };
  const incoming = { playerIds: [], pickIds: [] };
  const sides = { outgoing, incoming };
  for (const choice of document.querySelectorAll('#trade-assets input:checked')) {
    sides[choice.dataset.side][choice.dataset.kind].push(Number(choice.value));
  }
  return { partnerTeam: office.options.partner.teamCode, outgoing, incoming };
}

function selectedAssets(club, selection) {
  return {
    players: club.players.filter(asset => selection.playerIds.includes(asset.player.id)),
    picks: club.picks.filter(asset => selection.pickIds.includes(asset.id))
  };
}

function describeProjection(club, sent, received) {
  const payroll = assets => assets.players.reduce((total, asset) => total + asset.player.salary, 0);
  const value = (assets, side) => [...assets.players, ...assets.picks].reduce((sum, asset) => sum + asset[side], 0);
  const projected = {
    ...club.budget,
    payroll: club.budget.payroll + payroll(received) - payroll(sent),
    rosterSize: club.budget.rosterSize + received.players.length - sent.players.length
  };
  projected.capRoom = projected.salaryCap - projected.payroll - projected.reservedSalary;
  return { teamCode: club.teamCode, sentValue: value(sent, 'ownerValue'),
    receivedValue: value(received, 'partnerValue'), projected };
}

function showTradeProjection(preview) {
  const { controlled, partner } = office.options;
  const selected = tradeSelection();
  const outgoing = selectedAssets(controlled, selected.outgoing);
  const incoming = selectedAssets(partner, selected.incoming);
  const sides = [preview?.first || describeProjection(controlled, outgoing, incoming),
    preview?.second || describeProjection(partner, incoming, outgoing)];
  marketElement('trade-projection').replaceChildren(...sides.map(side => {
    const panel = document.createElement('div');
    const title = document.createElement('strong'); title.textContent = clubName(side.teamCode);
    const stats = document.createElement('span');
    const budget = side.projected;
    stats.textContent = `보냄 ${side.sentValue.toFixed(1)} · 받음 ${side.receivedValue.toFixed(1)} · 예상 연봉 ${currency.format(budget.payroll)} · 남은 캡 ${currency.format(budget.capRoom)} · 선수 ${budget.rosterSize}명 + 예약 ${budget.reservedSlots}`;
    panel.append(title, stats);
    return panel;
  }));
  marketElement('trade-issues').replaceChildren(...(preview?.issues || []).map(issue => {
    const li = document.createElement('li');
    li.textContent = `${issue.teamCode ? clubName(issue.teamCode) + ' · ' : ''}${issue.message}`;
    return li;
  }));
}

function updateTradeButtons() {
  for (const id of ['trade-preview', 'trade-submit']) {
    marketElement(id).disabled = office.busy || !office.options?.open;
  }
}

async function checkTrade(submit) {
  if (!office.options?.open || office.busy) return;
  const saveId = office.save.id;
  const terms = tradeSelection();
  const revision = office.revision;
  office.busy = true;
  updateTradeButtons();
  clearMarketMessage();
  try {
    const result = await marketRequest(saveId, submit ? '/trades' : '/trades/preview', 'POST', terms);
    if (office.save?.id !== saveId) return;
    if (submit && result.trade) {
      await refreshManagedRoster(saveId);
      await refreshOffice();
      marketMessage(`${clubName(result.trade.secondTeam)}와 트레이드가 성립했습니다.`);
    } else if (revision === office.revision) {
      const preview = submit ? result.preview : result;
      showTradeProjection(preview);
      marketMessage(preview.acceptable ? '현재 조건에서 성립 가능한 거래입니다.' : '거래 조건을 확인하세요.',
        !preview.acceptable);
    }
  } catch (error) { marketError(error); }
  finally { office.busy = false; updateTradeButtons(); }
}

function renderFreeAgents(board, saveId) {
  const budget = board.budget;
  marketElement('market-fa-budget').textContent =
    `남은 캡 ${currency.format(budget.capRoom)} · 영입 가능 ${budget.openSlots}명 · 예약 ${budget.reservedSlots}자리`
    + (board.acceptingOffers ? '' : ' · 드래프트 종료 후 제안 시작');
  const rows = board.players.map(agent => {
    const player = agent.player;
    const tr = row([player.name, player.position, player.age, player.ratings.overall, player.ratings.potential,
      currency.format(agent.minimumSalary)]);
    const competition = tr.insertCell();
    if (agent.contest) competition.append(offerDetails(agent.contest, false));
    else competition.textContent = '첫 제안부터 3일';
    const active = agent.contest?.offers.find(offer => offer.teamCode === office.save.teamCode && offer.status === 'ACTIVE');
    const actions = tr.insertCell(); actions.className = 'market-row-actions';
    const button = marketButton(active ? '제안 수정' : '계약 제안', () => openContract({
      saveId, playerId: player.id, mode: 'offer', name: player.name, minimum: agent.minimumSalary,
      maximum: budget.capRoom + (active?.annualSalary || 0), salary: active?.annualSalary || agent.minimumSalary,
      years: active?.years || 2
    }));
    button.disabled = !board.acceptingOffers || !active && (budget.openSlots === 0 || budget.capRoom < agent.minimumSalary);
    actions.append(button);
    if (active) actions.append(marketButton('취소', () => cancelOffer(saveId, player)));
    return tr;
  });
  marketElement('fa-players').replaceChildren(...(rows.length ? rows : [emptyRow(8, '검색 조건에 맞는 FA가 없습니다.')]));
  const entries = board.results.map(contest => {
    const item = document.createElement('li'); item.append(offerDetails(contest, true)); return item;
  });
  marketElement('fa-results').replaceChildren(...entries);
  if (!entries.length) marketElement('fa-results').textContent = '종료된 계약 경쟁이 없습니다.';
}

function offerDetails(contest, closed) {
  const details = document.createElement('details'); details.className = 'market-offers';
  const summary = document.createElement('summary');
  const active = contest.offers.filter(offer => offer.status === 'ACTIVE').length;
  summary.textContent = closed
    ? `${contest.resolvedOn} · ${contest.playerName} · ${contest.winnerTeam ? clubName(contest.winnerTeam) + ' 영입' : 'FA 잔류'}`
    : `${contest.closesOn} 종료 · 제안 ${active}건`;
  const list = document.createElement('ul');
  for (const offer of contest.offers) {
    const item = document.createElement('li');
    item.textContent = `${clubName(offer.teamCode)} · ${currency.format(offer.annualSalary)}/년 · ${offer.years}년 · ${offerLabel[offer.status]}${offer.decisionReason ? ' · ' + offer.decisionReason : ''}`;
    list.append(item);
  }
  details.append(summary, list);
  return details;
}

async function cancelOffer(saveId, player) {
  if (office.busy) return;
  office.busy = true;
  try {
    await marketRequest(saveId, `/free-agents/${player.id}/offer`, 'DELETE');
    if (office.save?.id === saveId) {
      await refreshOffice();
      marketMessage(`${player.name} 선수에게 낸 제안을 취소했습니다.`);
    }
  } catch (error) { marketError(error); }
  finally { office.busy = false; }
}

function openContract(terms) {
  if (office.busy) return;
  office.contract = terms;
  const renew = terms.mode === 'renew';
  marketElement('market-contract-title').textContent = `${terms.name} · ${renew ? '재계약' : 'FA 계약 제안'}`;
  const salary = marketElement('market-contract-salary');
  salary.min = terms.minimum;
  salary.value = terms.salary;
  marketElement('market-contract-years').value = terms.years;
  marketElement('market-contract-error').hidden = true;
  showContractLimit();
  marketElement('market-contract-dialog').showModal();
}

function showContractLimit() {
  const terms = office.contract;
  const years = Number(marketElement('market-contract-years').value);
  const maximum = terms.futureRooms ? Math.min(...terms.futureRooms.slice(0, years)) : terms.maximum;
  marketElement('market-contract-note').textContent =
    `최소 ${currency.format(terms.minimum)} · 최대 ${currency.format(Math.max(0, maximum))}. ${terms.mode === 'renew'
      ? '현재 계약이 끝난 뒤 새 연봉과 기간이 적용됩니다.' : '첫 제안 후 게임 날짜로 3일이 지나면 계약이 결정됩니다.'}`;
  marketElement('market-contract-salary').max = Math.max(0, maximum);
  marketElement('market-contract-apply').disabled = maximum < terms.minimum;
}

async function submitContract(event) {
  event.preventDefault();
  if (office.busy || !office.contract) return;
  const { saveId, playerId, mode, name } = office.contract;
  const renew = mode === 'renew';
  const path = renew ? `/roster/${playerId}/renew` : `/free-agents/${playerId}/offer`;
  const terms = { annualSalary: Number(marketElement('market-contract-salary').value),
    years: Number(marketElement('market-contract-years').value) };
  const button = marketElement('market-contract-apply');
  const errorField = marketElement('market-contract-error');
  office.busy = true;
  button.disabled = true;
  errorField.hidden = true;
  try {
    const result = await marketRequest(saveId, path, renew ? 'POST' : 'PUT', terms);
    if (office.save?.id !== saveId) return;
    marketElement('market-contract-dialog').close();
    if (renew) await refreshManagedRoster(saveId);
    await refreshOffice();
    marketMessage(renew ? `${name} 선수의 다음 계약을 예약했습니다.` : `제안을 저장했습니다. 경쟁 종료일은 ${result.closesOn}입니다.`);
  } catch (error) {
    errorField.textContent = error.message;
    errorField.hidden = false;
  } finally { office.busy = false; button.disabled = false; }
}

function renderActivity(trades, contracts) {
  office.activity = [...trades.map(trade => ({
    date: trade.gameDate, type: trade.automatic ? 'AUTO' : 'TRADE',
    teams: [trade.firstTeam, trade.secondTeam].map(clubName).join(' ↔ '),
    description: trade.assets.map(asset => {
      const name = asset.assetKind === 'PLAYER' ? asset.playerName : `${asset.draftYear}년 ${asset.draftRound}R (${asset.originalTeam})`;
      return `${name} → ${asset.toTeam}`;
    }).join(' · ')
  })), ...contracts.map(activity => ({
    date: activity.gameDate, type: activity.kind, teams: clubName(activity.teamCode),
    description: `${activity.playerName} · ${currency.format(activity.annualSalary)}/년 · ${activity.contractEndYear}년 만료`
  }))].sort((a, b) => b.date.localeCompare(a.date));
  filterActivity();
}

function filterActivity() {
  const type = marketElement('market-history-type').value;
  const records = office.activity.filter(activity => type === 'ALL' || type === activity.type);
  marketElement('market-activity').replaceChildren(...(records.length
    ? records.map(activity => row([activity.date, activityLabel[activity.type], activity.teams, activity.description]))
    : [emptyRow(4, '표시할 거래 기록이 없습니다.')]));
}

for (const button of officeTabs) {
  button.addEventListener('click', () => {
    office.tab = button.dataset.marketTab;
    clearMarketMessage();
    showOfficeTab();
    refreshOffice().catch(marketError);
  });
}
marketElement('trade-partner').addEventListener('change', () => { clearMarketMessage(); refreshOffice().catch(marketError); });
marketElement('trade-form').addEventListener('change', () => { clearMarketMessage(); showTradeProjection(); });
marketElement('trade-form').addEventListener('submit', event => { event.preventDefault(); checkTrade(true); });
marketElement('trade-preview').addEventListener('click', () => checkTrade(false));
marketElement('fa-position').replaceChildren(...['', 'PG', 'SG', 'SF', 'PF', 'C', 'G', 'F', 'GF', 'FG', 'FC', 'CF']
  .map(position => option(position, position || '전체')));
for (const id of ['fa-position', 'fa-sort']) marketElement(id).addEventListener('change', () => refreshOffice().catch(marketError));
marketElement('fa-filters').addEventListener('submit', event => { event.preventDefault(); refreshOffice().catch(marketError); });
marketElement('market-history-type').addEventListener('change', filterActivity);
marketElement('market-contract-form').addEventListener('submit', submitContract);
marketElement('market-contract-years').addEventListener('change', showContractLimit);
marketElement('market-contract-close').addEventListener('click', () => marketElement('market-contract-dialog').close());
