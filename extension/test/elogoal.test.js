// The Elo goal's logic (elogoal.js).
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { parseTarget, direction, reached, autoGoalFor, userIdFromCookie, eloFrom, nextStep, goalLabel } from '../src/elogoal.js';

test('a typed target is a whole number in range', () => {
  assert.equal(parseTarget('500'), 500);
  assert.equal(parseTarget(' 1234.4 '), 1234);
  assert.equal(parseTarget(''), null);
  assert.equal(parseTarget('abc'), null);
  assert.equal(parseTarget('50'), null);
  assert.equal(parseTarget('5000'), null);
});

test('going down loses until at or below the target, going up wins until at or above', () => {
  const down = { target: 500, direction: direction(900, 500) };
  assert.equal(down.direction, 'down');
  assert.equal(autoGoalFor(down), 'lose');
  assert.equal(reached(down, 510), false);
  assert.equal(reached(down, 500), true);
  assert.equal(reached(down, 488), true);
  const up = { target: 1000, direction: direction(900, 1000) };
  assert.equal(autoGoalFor(up), 'win');
  assert.equal(reached(up, 995), false);
  assert.equal(reached(up, 1012), true);
  assert.equal(direction(700, 700), null);
});

test('reads the user id from the jwt cookie and the rating from the matches answer', () => {
  const payload = Buffer.from(JSON.stringify({ sub: 12345, exp: 1 })).toString('base64url');
  assert.equal(userIdFromCookie(`a=1; jwt_token=xx.${payload}.sig; b=2`), '12345');
  assert.equal(userIdFromCookie('a=1'), null);
  assert.equal(userIdFromCookie('jwt_token=broken'), null);
  assert.equal(eloFrom({ eloRating: 933, matchHistory: [] }), 933);
  assert.equal(eloFrom({}), null);
  assert.equal(eloFrom(null), null);
});

test('the next step follows the page Duolingo shows', () => {
  assert.equal(nextStep({ path: '/chess-match', hasNext: true, hasPlay: false, inGame: true }), 'continue');
  assert.equal(nextStep({ path: '/chess-match', hasNext: false, hasPlay: false, inGame: true }), 'play');
  assert.equal(nextStep({ path: '/chess-match', hasNext: false, hasPlay: false, inGame: false }), 'wait');
  assert.equal(nextStep({ path: '/learn', hasNext: false, hasPlay: true, inGame: false }), 'check-elo');
  assert.equal(nextStep({ path: '/shop', hasNext: false, hasPlay: false, inGame: false }), 'go-home');
  assert.equal(goalLabel({ target: 500, direction: 'down', games: 2 }, 870), 'Elo goal · 870 → 500 · losing · game 3');
});
