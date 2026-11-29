import { useEffect, useRef, useState } from 'react';
import { playerName, matchesName } from './names/index.js';
import { Help } from './ui.jsx';

const dollars = new Intl.NumberFormat('en-US', { style: 'currency', currency: 'USD', maximumFractionDigits: 0 });
const ratingClass = value => value >= 70 ? 'strong' : value >= 60 ? 'steady' : 'developing';
const skills = { inside: '골밑슛', midrange: '미드레인지', threePoint: '3점슛', freeThrow: '자유투',
  passing: '패스', dribbling: '드리블', defense: '수비', rebounding: '리바운드', speed: '속도',
  offensiveIq: '공격 지능', defensiveIq: '수비 지능' };

function OpeningProfile({ player, club }) {
  const source = player.historical ?? {};
  const season = source.nbaDebutSeasonEndYear;
  const ratingsSource = source.ratingsSource ?? '';
  const measured = { height: '신장', weight: '체중', position: '포지션' };
  const sourceLabel = (value, basis) => value && basis === 'GAME_ESTIMATE' ? value + ' · 게임용 추정' : value;
  const rosterBasis = source.rosterBasis === 'GAME_FA' ? '게임용 자유계약 선수 추정'
    : source.rosterBasis?.startsWith('FIRST_GAME_INACTIVE_') ? '팀 첫 경기 비활성 명단 ' + source.rosterBasis.slice(-10)
      : source.rosterBasis?.startsWith('FIRST_REGULAR_GAME_') ? '팀 첫 경기 ' + source.rosterBasis.slice(-10) : '';
  const fields = {
    '출생': source.birthDate || (source.birthYear && source.birthYear + '년 · 나이 추정'),
    '신장 · 체중': player.heightInches + ' in · ' + player.weightPounds + ' lb',
    '개막 연봉': sourceLabel(player.salary > 0 ? dollars.format(player.salary) : '', source.salaryBasis),
    '개막 계약 만료': sourceLabel(player.contractEndYear > 0 ? player.contractEndYear + '년' : '', source.contractEndBasis),
    'NBA 데뷔 시즌': season && (season - 1) + '–' + String(season).slice(-2),
    '실제 드래프트': source.historicalDraftPick > 0 && source.historicalDraftYear + '년 전체 ' + source.historicalDraftPick + '번',
    '개막 투웨이 소속': source.openingTwoWayTeam && club(source.openingTwoWayTeam),
    '개막 명단 근거': rosterBasis,
    '추정 프로필 항목': source.measurementsBasis?.split(',').map(item => measured[item] || item).join(', '),
    '초기 능력치 산정': ratingsSource === 'BBGM_GAME_RATING' ? 'Basketball GM 게임 수치'
      : ratingsSource.startsWith('BOX_RS_') ? '개막 이전 정규시즌 경기 기록 기반'
        : ratingsSource.startsWith('RAPTOR_') ? 'RAPTOR 경기 자료 기반'
          : ratingsSource.startsWith('POSITION_AGE_SIZE') ? '포지션·나이·체격 기반 추정' : '',
  };
  return <details className="opening-profile">
    <summary>실제 선수 원본 정보</summary>
    <dl className="skill-grid">{Object.entries(fields).filter(([, value]) => value).map(([label, value]) =>
      <div key={label}><dt>{label}</dt><dd>{value}</dd></div>)}</dl>
  </details>;
}

export function RosterPage({ game, teams, club, api, revision, catalog }) {
  const [code, setCode] = useState(game.save.teamCode);
  const [roster, setRoster] = useState(null);
  const [search, setSearch] = useState('');
  const [sort, setSort] = useState('overall');
  const [profile, setProfile] = useState(null);
  const [facts, setFacts] = useState(null);
  const [error, setError] = useState('');
  const details = useRef(null);
  const managed = code === game.save.teamCode;
  const current = managed ? game : roster?.teamCode === code ? roster : null;

  useEffect(() => {
    if (managed) return;
    const controller = new AbortController();
    api(`/roster?team=${encodeURIComponent(code)}`, { signal: controller.signal }).then(setRoster)
      .catch(problem => { if (!controller.signal.aborted) setError(problem.message); });
    return () => controller.abort();
  }, [code, api, managed, revision]);

  useEffect(() => {
    if (!profile || !profile.sourcePlayerId || catalog?.dataKind !== 'REAL') return;
    const controller = new AbortController();
    api(`/api/players/${encodeURIComponent(profile.sourcePlayerId)}`, { signal: controller.signal }).then(setFacts)
      .catch(() => {});
    return () => controller.abort();
  }, [profile, api, catalog?.dataKind]);

  useEffect(() => {
    const dialog = details.current;
    if (dialog && !dialog.open) dialog.showModal();
    return () => dialog?.close();
  }, [profile]);

  const rows = current?.roster.filter(player => matchesName(player, search)
    || (search.trim() && player.position.toLowerCase().includes(search.trim().toLowerCase())))
    .sort((a, b) => sort === 'name' ? a.name.localeCompare(b.name)
      : (sort === 'salaryAsc' ? a.salary - b.salary : (b.ratings[sort] ?? b[sort]) - (a.ratings[sort] ?? a[sort]))
        || a.name.localeCompare(b.name)) || [];

  return <>
    <section className="panel">
      <div className="filters">
        <label>구단 <select aria-label="구단" value={code} onChange={event => { setCode(event.target.value); setError(''); setProfile(null); }}>
          {teams.map(team => <option key={team.code} value={team.code}>{club(team.code)}</option>)}
        </select></label>
        <label>선수 검색 <input type="search" value={search} placeholder="영어·한국어 이름, 포지션" onChange={e => setSearch(e.target.value)} /></label>
        <label>정렬 <select aria-label="정렬" value={sort} onChange={e => setSort(e.target.value)}>
          <option value="overall">종합 능력치</option><option value="potential">잠재력</option><option value="name">이름</option>
          <option value="age">나이</option><option value="salary">연봉 높은 순</option><option value="salaryAsc">연봉 낮은 순</option>
        </select></label>
      </div>
      {error && <p className="error" role="alert">{error}</p>}
      {current ? <>
        <p className="muted">{club(code)} · {current.roster.length}명 · 총연봉 {dollars.format(current.payroll)} / {dollars.format(current.salaryCap)}</p>
        <div className="table-wrap"><table><thead><tr><th>선수</th><th>포지션 <Help term="포지션" /></th><th>나이</th>
          <th>종합 <Help term="종합 능력치" /></th><th>잠재력 <Help term="잠재력" /></th><th>연봉</th><th>계약 만료 <Help term="계약 만료" /></th></tr></thead>
          <tbody>{rows.map(player => <tr key={player.id}>
            <td>{playerName(player)}{player.starter && <small className="muted"> · 선발</small>} <button type="button" className="text-button" onClick={() => { setFacts(null); setProfile(player); }}>더보기</button></td>
            <td>{player.position}</td><td>{player.age}</td>
            <td><span className={`rating ${ratingClass(player.ratings.overall)}`}>{player.ratings.overall}</span></td>
            <td><span className={`rating ${ratingClass(player.ratings.potential)}`}>{player.ratings.potential}</span></td>
            <td>{dollars.format(player.salary)}</td><td>{player.contractEndYear || '—'}</td>
          </tr>)}</tbody></table></div>
        {!rows.length && <p className="notice">검색 조건과 일치하는 선수가 없습니다.</p>}
      </> : !error && <p role="status">선수단을 불러오는 중입니다.</p>}
    </section>
    {profile && <dialog ref={details} aria-label="선수 상세" onCancel={() => setProfile(null)}>
      <div className="section-heading"><h2>{playerName(profile)}</h2><button onClick={() => setProfile(null)}>상세 닫기</button></div>
      <p>{profile.position} · {profile.age}세 · 출전 시간 {profile.rotationMinutes}분 · 연봉 {dollars.format(profile.salary)}</p>
      <div className="skill-grid">{Object.entries(skills).map(([field, label]) => <div key={field}><span>{label}</span><b className={`rating ${ratingClass(profile.ratings[field])}`}>{profile.ratings[field]}</b></div>)}</div>
      {facts && <OpeningProfile player={facts} club={club} />}
    </dialog>}
  </>;
}
