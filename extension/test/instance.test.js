// One Knightlingo per tab: the newest copy claims the tab and clears what older copies left.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { claimTab, UI_SELECTOR } from '../src/instance.js';

function fakeRoot(children) {
  const attributes = {};
  return {
    children,
    getAttribute: (name) => attributes[name] ?? null,
    setAttribute: (name, value) => { attributes[name] = value; },
    querySelectorAll: (selector) => {
      assert.equal(selector, UI_SELECTOR);
      return children.filter((child) => child.ours);
    },
  };
}
const element = (root, ours) => {
  const node = { ours, remove: () => { root.children.splice(root.children.indexOf(node), 1); } };
  root.children.push(node);
  return node;
};

test('the newest copy owns the tab and the older one learns it', () => {
  const root = fakeRoot([]);
  const first = claimTab(root);
  assert.equal(first.owns(), true);
  const second = claimTab(root);
  assert.equal(second.owns(), true);
  assert.equal(first.owns(), false);
});

test('claiming the tab removes leftover Knightlingo elements only', () => {
  const root = fakeRoot([]);
  element(root, true); // a dock left by a copy whose code is gone
  element(root, true); // its arrow
  const page = element(root, false);
  claimTab(root);
  assert.deepEqual(root.children, [page]);
});
