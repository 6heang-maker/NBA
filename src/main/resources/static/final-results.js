async function loadFinalResults(save) {
  const panel = document.querySelector('#final-results');
  panel.hidden = true;
  if (!save.finished) return;
  const summary = await request(`/api/saves/${save.id}/season/final-results`);
  if (currentSave?.id !== save.id) return;
  document.querySelector('#final-team').textContent = clubName(summary.teamCode);
  document.querySelector('#final-date').textContent = `시뮬레이션 종료 ${summary.endDate}`;
  document.querySelector('#final-totals').replaceChildren(
    metric('전체 전적', `${summary.wins}승 ${summary.losses}패`),
    metric('전체 승률', percentage(summary.winPercentage)),
    metric('플레이오프 진출', `${summary.playoffAppearances}회`),
    metric('NBA 우승', `${summary.titles}회`)
  );
  document.querySelector('#final-seasons').replaceChildren(...summary.seasons.map(season => row([
    seasonName(season.year), clubName(season.champion), `${season.standing.wins}승 ${season.standing.losses}패`,
    `${season.standing.conference === 'EAST' ? '동부' : '서부'} ${season.standing.rank}위`, season.madePlayoffs ? '진출' : '탈락'
  ])));
  document.querySelector('#final-records').replaceChildren(
    archiveTable('시즌별 내 구단 주요 선수', ['시즌', '선수', '경기', '평균 득점', '평균 리바운드', '평균 어시스트'],
      summary.seasons.flatMap(season => season.leaders.map(player => [seasonName(season.year), player.name,
        player.games, player.pointsPerGame.toFixed(1), player.reboundsPerGame.toFixed(1), player.assistsPerGame.toFixed(1)]))),
    archiveTable(`최종 선수단 (${summary.roster.length}명)`, ['선수', '포지션', '나이', '종합', '연봉', '계약 종료'],
      summary.roster.map(player => [player.name, player.position, player.age, player.ratings.overall,
        currency.format(player.salary), player.contractEndYear])),
    archiveTable(`리그 트레이드 (${summary.trades.length}건)`, ['날짜', '구단', '이동 자산'],
      summary.trades.map(trade => [trade.gameDate, `${clubName(trade.firstTeam)} ↔ ${clubName(trade.secondTeam)}`,
        trade.assets.map(asset => `${asset.playerName || `${asset.draftYear}년 ${asset.draftRound}R (${asset.originalTeam})`}`
          + ` → ${asset.toTeam}`).join(' · ')])),
    ...summary.drafts.map(draft => archiveTable(`${draft.year}년 드래프트 (${draft.picks.length}명)`,
      ['순번', '지명 구단', '원래 지명권', '선수', '계약 상태'], draft.picks.map(pick => [pick.number,
        clubName(pick.team), clubName(pick.originalTeam), pick.player.name, rookieStatus[pick.status]]))),
    archiveTable(`FA 영입 (${summary.signings.length}건)`, ['날짜', '구단', '선수', '연봉', '기간'],
      summary.signings.map(signing => [signing.date, clubName(signing.teamCode), signing.playerName,
        currency.format(signing.annualSalary), `${signing.years}년`])),
    archiveTable(`은퇴 (${summary.retired.length}명)`, ['시즌', '선수', '나이', '마지막 구단', '종합', '정규시즌 득점'],
      summary.retired.map(player => [seasonName(player.year), player.playerName, player.age,
        player.lastTeam ? clubName(player.lastTeam) : '—', player.overall, player.points]))
  );
  panel.hidden = false;
}

function seasonName(year) { return `${year - 1}–${String(year).slice(-2)}`; }

function archiveTable(title, columns, records) {
  const details = document.createElement('details');
  const summary = document.createElement('summary'); summary.textContent = title;
  const wrap = document.createElement('div'); wrap.className = 'table-wrap';
  const table = document.createElement('table');
  table.createTHead().append(row(columns, 'th'));
  table.createTBody().append(...(records.length ? records.map(record => row(record)) : [emptyRow(columns.length, '기록 없음')]));
  wrap.append(table); details.append(summary, wrap);
  return details;
}
