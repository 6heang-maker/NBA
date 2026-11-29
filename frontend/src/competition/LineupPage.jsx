import { useState } from 'react';
import { Link } from 'react-router-dom';
import { matchesPlayerName, playerName } from '../names/index.js';
import { money, Rating, RatingDetails, ResourceStatus, useOperationData } from '../operations/common.jsx';
import { Help } from '../ui.jsx';
import { EmptyRow, Feedback, Panel, Table, TeamFilter, tactics, useAction, useResource } from './common.jsx';

const playerMinuteLimit = 40;
const teamMinutes = 240;
const tacticLabels = { offenseStyle: '공격 방식', defenseStyle: '수비 방식', paceStyle: '공격 속도' };
const sortLabels = { rotation: '선발 및 출전 시간', overall: '종합 능력치', salary: '연봉 높은 순', name: '이름' };

function comparePlayers(a, b, sort) {
  if (sort === 'rotation') return Number(b.starter) - Number(a.starter) || b.rotationMinutes - a.rotationMinutes || a.name.localeCompare(b.name);
  if (sort === 'overall') return b.ratings.overall - a.ratings.overall || a.name.localeCompare(b.name);
  if (sort === 'salary') return b.salary - a.salary || a.name.localeCompare(b.name);
  return a.name.localeCompare(b.name);
}

export function LineupPage(props) {
  return <Lineup key={props.game.save.id} {...props} />;
}

function Lineup(props) {
  const { game, dashboard, teams, club, api, mutate, busy, revision } = props;
  const team = game.save.teamCode;
  const opponents = teams.filter(item => item.code !== team);
  const next = dashboard.nextTeamGame;
  const nextOpponent = next && (next.homeTeamCode === team ? next.awayTeamCode : next.homeTeamCode);
  const [opponent, setOpponent] = useState(nextOpponent || opponents[0]?.code || '');
  const [search, setSearch] = useState('');
  const [sort, setSort] = useState('rotation');
  const [rotationDraft, setRotationDraft] = useState({});
  const [tacticDraft, setTacticDraft] = useState({});
  const [showNeeds, setShowNeeds] = useState(false);
  const lineup = useOperationData(props, opponent ? '/matchup?' + new URLSearchParams({ opponent }) : null);
  const needs = useResource(api, showNeeds ? '/lineup/needs' : null, revision);
  const { run, feedback } = useAction();
  const tacticAction = useAction();
  const { data } = lineup;
  const roster = data?.homeRoster ?? [];
  const rotation = [...roster].sort((a, b) => comparePlayers(a, b, sort))
    .map(player => ({ ...player, minutes: player.rotationMinutes, ...rotationDraft[player.id] }));
  const visible = rotation.filter(player => matchesPlayerName(player, search));
  const validMinutes = rotation.every(player => Number.isInteger(player.minutes)
    && player.minutes >= (player.starter ? 1 : 0) && player.minutes <= playerMinuteLimit);
  const totalMinutes = rotation.reduce((sum, player) => sum + (Number(player.minutes) || 0), 0);
  const starters = rotation.filter(player => player.starter).length;
  const validRotation = validMinutes && totalMinutes === teamMinutes && starters === 5;
  const eligible = roster.filter(player => player.rotationMinutes > 0);
  const tactic = { ...data?.homeTactic, ...tacticDraft };
  const featuredId = eligible.find(player => player.id === Number(tactic.featuredPlayerId))?.id ?? '';
  const readOnly = busy || lineup.loading || game.save.finished;
  const featured = tactic.offenseStyle === 'FEATURED';

  function editRotation(playerId, patch) {
    setRotationDraft(current => ({ ...current, [playerId]: { ...current[playerId], ...patch } }));
  }

  async function saveRotation(event) {
    event.preventDefault();
    if (readOnly || !validRotation) return;
    const payload = rotation.map(({ id, starter, minutes }) => ({ playerId: id, starter, minutes }));
    const result = await run(() => mutate('/lineup', { method: 'PUT', body: { opponentTeamCode: opponent, rotation: payload } }),
      '선발 선수와 출전 시간을 저장했습니다.');
    if (result) setRotationDraft({});
  }

  async function automaticallySet(mode) {
    if (readOnly) return;
    const message = mode === 'MINUTES' ? '저장된 선발 선수의 출전 시간을 자동으로 배정했습니다.' : '선발 선수와 출전 시간을 자동으로 저장했습니다.';
    const result = await run(() => mutate('/lineup/auto', { body: { opponentTeamCode: opponent, mode } }), message);
    if (result) setRotationDraft({});
  }

  async function saveTactic(event) {
    event.preventDefault();
    if (readOnly || (featured && !featuredId)) return;
    const result = await tacticAction.run(() => mutate('/tactic', {
      method: 'PUT',
      body: {
        offenseStyle: tactic.offenseStyle,
        defenseStyle: tactic.defenseStyle,
        paceStyle: tactic.paceStyle,
        featuredPlayerId: featured ? featuredId : null,
      },
    }), '전술을 저장했습니다.');
    if (result) setTacticDraft({});
  }

  return <>
    <Panel title="선발 및 출전 시간" description="선발 5명의 출전 시간을 1분 이상 지정하세요. 선수당 최대 40분, 팀 합계는 240분입니다.">
      <div className="filters">
        <TeamFilter teams={opponents} value={opponent} onChange={setOpponent} allowAll={false} label="비교할 상대 구단" />
        <label>선수 검색<input type="search" placeholder="영어·한국어 선수명" value={search}
          onChange={event => setSearch(event.target.value)} /></label>
        <label>정렬<select value={sort} onChange={event => setSort(event.target.value)}>
          {Object.entries(sortLabels).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
        </select></label>
      </div>
      <Feedback feedback={feedback} />
      <ResourceStatus {...lineup} />
      {data && <>
        <div className="actions">
          {!game.save.finished && <>
            <button type="button" disabled={readOnly} onClick={() => automaticallySet('ALL')}>자동 라인업 구성</button>
            <button type="button" disabled={readOnly || Object.keys(rotationDraft).length > 0}
              onClick={() => automaticallySet('MINUTES')}>출전 시간 자동 설정</button>
          </>}
          <button type="button" aria-expanded={showNeeds} disabled={busy}
            onClick={() => setShowNeeds(value => !value)}>부족한 포지션 확인</button>
        </div>
        {showNeeds && (needs.error ? <p className="error" role="alert">{needs.error}</p> : needs.data
          ? <p className="muted">
            {needs.data.missingPositions.length ? '부족한 포지션 ' + needs.data.missingPositions.join(', ') + ' · ' : '모든 포지션에 선수가 있습니다. '}
            {needs.data.playersNeeded > 0 ? '최소 선수단까지 ' + needs.data.playersNeeded + '명 필요' : '최소 선수단 인원 충족'}
          </p> : <p role="status">선수단 구성을 확인하고 있습니다.</p>)}
        <form onSubmit={saveRotation}>
          <p aria-live="polite" className={validRotation ? 'positive' : 'muted'}>
            선발 {starters}/5명 · 출전 시간 {totalMinutes}/{teamMinutes}분 <Help term="출전 시간" />
          </p>
          <Table label={club(team) + ' 라인업'} headings={['선수', '포지션', '종합', '연봉', '선발', '출전 시간 (분)', '세부 능력치']}>
            {visible.map(player => (
              <tr key={player.id}>
                <th scope="row">{playerName(player)}</th><td>{player.position}</td>
                <td><Rating value={player.ratings.overall} /></td><td>{money(player.salary)}</td>
                <td><input type="checkbox" aria-label={playerName(player) + ' 선발'} checked={player.starter} disabled={readOnly}
                  onChange={event => editRotation(player.id, { starter: event.target.checked })} /></td>
                <td><input type="number" aria-label={playerName(player) + ' 출전 시간'} min={player.starter ? 1 : 0}
                  max={playerMinuteLimit} step={1} size={4} value={player.minutes} disabled={readOnly}
                  onChange={event => editRotation(player.id, {
                    minutes: event.target.value === '' ? '' : Math.min(playerMinuteLimit, Number(event.target.value)),
                  })} /></td>
                <td><RatingDetails ratings={player.ratings} /></td>
              </tr>
            ))}
            {visible.length === 0 && <EmptyRow span={7}>조건에 맞는 선수가 없습니다.</EmptyRow>}
          </Table>
          {!game.save.finished && <div className="actions">
            <button className="primary" disabled={readOnly || !validRotation || !Object.keys(rotationDraft).length}>라인업 저장</button>
            <button type="button" disabled={readOnly || !Object.keys(rotationDraft).length}
              onClick={() => setRotationDraft({})}>편집 취소</button>
          </div>}
        </form>
      </>}
    </Panel>
    {data && <>
      <Panel title="전술" description="공격, 수비, 경기 속도를 조정합니다. 핵심 선수는 저장된 라인업에서 출전 시간이 있어야 합니다.">
        <form onSubmit={saveTactic}>
          <div className="filters">
            {Object.entries(tactics).map(([field, options]) => <label key={field}>{tacticLabels[field]}
              <select value={tactic[field]} disabled={readOnly} onChange={event =>
                setTacticDraft(current => ({ ...current, [field]: event.target.value }))}>
                {Object.entries(options).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
              </select>
            </label>)}
            {featured && <label>핵심 선수<select aria-label="핵심 선수" value={featuredId} required disabled={readOnly}
              onChange={event => setTacticDraft(current => ({ ...current, featuredPlayerId: event.target.value }))}>
              <option value="">선수 선택</option>
              {eligible.map(player => <option key={player.id} value={player.id}>{playerName(player)} · {player.rotationMinutes}분</option>)}
            </select></label>}
            {!game.save.finished && <button className="primary" disabled={readOnly || featured && !featuredId}>전술 저장</button>}
          </div>
          <Feedback feedback={tacticAction.feedback} />
        </form>
      </Panel>
      <Panel title={club(opponent) + ' 비교'}>
        <p className="muted">{Object.entries(tactics).map(([field, options]) => options[data.awayTactic[field]]).join(' · ')}</p>
        <Table label={club(opponent) + ' 선수단'} headings={['선수', '포지션', '종합', '선발', '출전 시간', '세부 능력치']}>
          {data.awayRoster.map(player => <tr key={player.id}>
            <th scope="row">{playerName(player)}</th><td>{player.position}</td><td><Rating value={player.ratings.overall} /></td>
            <td>{player.starter ? '선발' : '—'}</td><td>{player.rotationMinutes}분</td><td><RatingDetails ratings={player.ratings} /></td>
          </tr>)}
        </Table>
        <Link to={dashboard.phase === 'PLAYOFFS' ? '/playoffs' : '/games'}>경기 진행</Link>
      </Panel>
    </>}
  </>;
}
