import assert from 'node:assert/strict';
import test from 'node:test';
import { matchesPlayerName, playerName } from '../src/names/playerNames.js';

test('player search accepts English, accented names, and Korean with or without spaces', () => {
  const player = { name: 'Luka Dončić' };
  assert.equal(playerName(player), 'Luka Dončić (루카 돈치치)');
  assert.ok(matchesPlayerName(player, 'luka doncic'));
  assert.ok(matchesPlayerName(player, '루카 돈치치'));
  assert.ok(matchesPlayerName(player, '루카돈치치'));
  assert.ok(matchesPlayerName({ playerName: 'Nikola Jokić' }, '요키치'));
  assert.equal(player.name, 'Luka Dončić');
});

test('a full search phrase keeps the draft prospect number attached to the name', () => {
  assert.ok(matchesPlayerName('가상 2019 드래프트 후보 01', '드래프트 후보 01'));
  assert.ok(!matchesPlayerName('가상 2019 드래프트 후보 02', '드래프트 후보 01'));
  assert.ok(matchesPlayerName('가상 2019 드래프트 후보 02', '  '));
});
