import { createContext, useCallback, useContext, useEffect, useRef, useState } from 'react';

const ownerStorage = 'nba-gm-save-key';
const selectedStorage = 'nba-gm-selected-save';
const GameContext = createContext(null);

function ownerKey() {
  const existing = localStorage.getItem(ownerStorage);
  if (existing) return existing;
  const key = Array.from(crypto.getRandomValues(new Uint8Array(32)), value => value.toString(16).padStart(2, '0')).join('');
  localStorage.setItem(ownerStorage, key);
  return key;
}

const messages = {
  400: '입력값을 확인하고 다시 시도하세요.',
  401: '저장 접근 키를 확인하세요. 처음 게임을 만든 브라우저에서 열 수 있습니다.',
  404: '선택한 저장이나 기록을 찾을 수 없습니다.',
  409: '현재 게임 상태에서 진행할 수 없는 작업입니다. 시즌 단계와 구단 조건을 확인하세요.',
  423: '다른 작업을 저장하고 있습니다. 끝난 뒤 다시 시도하세요.',
};

async function request(path, options = {}) {
  const { body, headers, ...rest } = options;
  let response;
  try {
    response = await fetch(path, {
      ...rest,
      body: body != null && typeof body !== 'string' ? JSON.stringify(body) : body,
      headers: { 'X-Save-Key': ownerKey(), ...(body != null ? { 'Content-Type': 'application/json' } : {}), ...headers },
    });
  } catch {
    throw new Error('게임 서버에 연결할 수 없습니다. 실행 중인 PowerShell 터미널을 확인하세요.');
  }
  if (!response.ok) {
    const data = await response.json().catch(() => ({}));
    const detail = data.message || data.detail;
    const error = new Error(detail && /[가-힣]/.test(detail)
      ? detail : messages[response.status] || '요청을 처리하지 못했습니다. 서버 상태를 확인하세요.');
    error.status = response.status;
    throw error;
  }
  return response.status === 204 ? null : response.json();
}

export function GameProvider({ children }) {
  const [selected, setSelected] = useState(() => localStorage.getItem(selectedStorage));
  const [snapshot, setSnapshot] = useState(null);
  const [saves, setSaves] = useState([]);
  const [teams, setTeams] = useState([]);
  const [catalog, setCatalog] = useState(null);
  const [loading, setLoading] = useState(true);
  const [pending, setPending] = useState(false);
  const [message, setMessage] = useState('');
  const [loadError, setLoadError] = useState('');
  const [revision, setRevision] = useState(0);
  const locked = useRef(false);
  const selection = useRef(selected);
  const loadVersion = useRef(0);

  const club = useCallback(code => teams.find(team => team.code === code)?.name || code || '—', [teams]);
  const api = useCallback((path, options) => {
    if (path.startsWith('/api/')) return request(path, options);
    if (!selected) return Promise.reject(new Error('게임 저장을 먼저 선택하세요.'));
    return request(`/api/saves/${selected}${path}`, options);
  }, [selected]);

  const refresh = useCallback(async id => {
    const version = ++loadVersion.current;
    const base = `/api/saves/${id}`;
    const [game, dashboard, finances] = await Promise.all([
      request(base), request(`${base}/season`), request(`${base}/market/finances`),
    ]);
    if (selection.current === id && version === loadVersion.current) {
      setSnapshot({ game, dashboard, finances });
      setLoadError('');
    }
    return game.save;
  }, []);

  const initialize = useCallback(async () => {
    setLoading(true);
    setLoadError('');
    try {
      const [clubs, savedGames, mode] = await Promise.all([
        request('/api/teams'), request('/api/saves'), request('/api/catalog'),
      ]);
      setTeams(clubs);
      setSaves(savedGames);
      setCatalog(mode);
      if (selection.current && !savedGames.some(save => save.id === selection.current)) {
        selection.current = null;
        localStorage.removeItem(selectedStorage);
        setSelected(null);
        setSnapshot(null);
      }
      if (selection.current) await refresh(selection.current);
    } catch (error) {
      setLoadError(error.message);
    } finally {
      setLoading(false);
    }
  }, [refresh]);

  useEffect(() => { initialize(); }, [initialize]);

  function selectGame(id) {
    if (locked.current) return false;
    selection.current = id;
    localStorage.setItem(selectedStorage, id);
    setSelected(id);
    setSnapshot(null);
    setLoadError('');
    setMessage('');
    refresh(id).catch(error => {
      if (selection.current === id) setLoadError(error.message);
    });
    return true;
  }

  async function createGame(teamCode) {
    if (locked.current) return null;
    locked.current = true;
    setPending(true);
    setMessage('');
    try {
      const save = await request('/api/saves', { method: 'POST', body: { teamCode } });
      setSaves(current => [save, ...current.filter(item => item.id !== save.id)]);
      selection.current = save.id;
      localStorage.setItem(selectedStorage, save.id);
      setSelected(save.id);
      setSnapshot(null);
      try { await refresh(save.id); }
      catch (error) { setLoadError(error.message); }
      return save;
    } finally {
      locked.current = false;
      setPending(false);
    }
  }

  async function mutate(path, options = {}) {
    if (locked.current) throw new Error(messages[423]);
    locked.current = true;
    setPending(true);
    setMessage('');
    try {
      const result = await api(path, { method: 'POST', ...options });
      setRevision(value => value + 1);
      try {
        const updated = await refresh(selected);
        setSaves(current => current.map(save => save.id === selected ? updated : save));
      } catch {
        setMessage('작업은 저장됐습니다. 대시보드 정보를 읽지 못했으니 새로고침하세요.');
      }
      return result;
    } catch (error) {
      setMessage(error.message);
      throw error;
    } finally {
      locked.current = false;
      setPending(false);
    }
  }

  return <GameContext.Provider value={{
    ...snapshot, selected, teams, club, catalog, saves, loading, loadError, message, busy: pending,
    revision, api, mutate, selectGame, createGame, retry: initialize, clearMessage: () => setMessage(''),
  }}>{children}</GameContext.Provider>;
}

export function useGame() {
  return useContext(GameContext);
}
