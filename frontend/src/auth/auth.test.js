import { describe, it, expect } from 'vitest';
import { hasPermission, hasRole, isAdmin, visibleTabs, canSimulate } from './permissions';
import { toProfile, saveSession, getStoredUser, getToken, clearSession } from './session';
import { evaluatePassword, isPasswordValid, USERNAME_PATTERN } from './passwordPolicy';
import { PERSONAS } from '../test/utils';

describe('permissions', () => {
  it('checks permissions and roles; nothing is granted without a user', () => {
    expect(hasPermission(PERSONAS.auditor, 'PII_DECRYPT')).toBe(true);
    expect(hasPermission(PERSONAS.operator, 'PII_DECRYPT')).toBe(false);
    expect(hasPermission(null, 'LOGS_VIEW')).toBe(false);
    expect(hasPermission({ permissions: 'LOGS_VIEW' }, 'LOGS_VIEW')).toBe(false); // malformed -> deny
    expect(hasRole(PERSONAS.admin, 'ROLE_ADMIN')).toBe(true);
    expect(isAdmin(PERSONAS.operator)).toBe(false);
    expect(hasRole({ roles: [{ name: 'ROLE_ADMIN' }] }, 'ROLE_ADMIN')).toBe(true); // object form
  });

  it('visible tabs per persona (RBAC table)', () => {
    expect(visibleTabs(PERSONAS.admin)).toEqual(['dashboard', 'transactions', 'servers', 'logs', 'users', 'alerts', 'incidents', 'ingestion', 'audit', 'retention', 'settings']);
    expect(visibleTabs(PERSONAS.operator)).toEqual(['dashboard', 'transactions', 'servers', 'logs', 'alerts', 'incidents', 'ingestion']);
    expect(visibleTabs(PERSONAS.auditor)).toEqual(['dashboard', 'transactions', 'servers', 'logs', 'audit']);
    expect(visibleTabs(PERSONAS.support)).toEqual(['dashboard', 'transactions', 'servers', 'logs']);
    expect(visibleTabs(null)).toEqual([]);
  });

  it('incidents follow ALERTS_MANAGE and the PII audit log follows PII_DECRYPT', () => {
    expect(visibleTabs({ roles: [], permissions: ['ALERTS_MANAGE'] })).toEqual(['alerts', 'incidents']);
    expect(visibleTabs({ roles: [], permissions: ['PII_DECRYPT'] })).toEqual(['audit']);
    expect(visibleTabs(PERSONAS.support)).not.toContain('incidents');
    expect(visibleTabs(PERSONAS.operator)).not.toContain('audit');
  });

  it('the ingestion page follows SERVERS_MANAGE', () => {
    expect(visibleTabs({ roles: [], permissions: ['SERVERS_MANAGE'] })).toEqual(['ingestion']);
    expect(visibleTabs(PERSONAS.support)).not.toContain('ingestion');
    expect(visibleTabs(PERSONAS.auditor)).not.toContain('ingestion');
  });

  it('simulation needs SERVERS_MANAGE and the server-side feature flag', () => {
    expect(canSimulate(PERSONAS.operator)).toBe(true);
    expect(canSimulate({ ...PERSONAS.operator, features: { simulationEnabled: false } })).toBe(false);
    expect(canSimulate({ ...PERSONAS.operator, features: undefined })).toBe(false);
    expect(canSimulate(PERSONAS.support)).toBe(false);
  });
});

describe('session storage', () => {
  it('never persists the token inside the profile', () => {
    const profile = saveSession({ ...PERSONAS.operator, token: 'jwt-1', password: 'should-not-be-here' });
    expect(profile).not.toHaveProperty('token');
    expect(profile).not.toHaveProperty('password');
    expect(getToken()).toBe('jwt-1');
    expect(localStorage.getItem('nib_user')).not.toContain('jwt-1');
    expect(localStorage.getItem('nib_user')).not.toContain('should-not-be-here');
  });

  it('a /auth/me response (token: null) keeps the existing token', () => {
    saveSession({ ...PERSONAS.operator, token: 'jwt-1' });
    saveSession({ ...PERSONAS.operator, token: null, permissions: ['LOGS_VIEW'] });
    expect(getToken()).toBe('jwt-1');
    expect(getStoredUser().permissions).toEqual(['LOGS_VIEW']);
  });

  it('getStoredUser requires both a token and a valid profile', () => {
    localStorage.setItem('nib_user', JSON.stringify(PERSONAS.admin));
    expect(getStoredUser()).toBeNull();
    localStorage.setItem('nib_token', 't');
    expect(getStoredUser().username).toBe('admin');
    localStorage.setItem('nib_user', '{"roles":["ROLE_ADMIN"]}');
    expect(getStoredUser()).toBeNull();
    clearSession();
    expect(getToken()).toBeNull();
    expect(localStorage.getItem('nib_user')).toBeNull();
  });

  it('toProfile normalises missing fields to safe defaults', () => {
    expect(toProfile({ username: 'x' })).toEqual({ username: 'x', roles: [], permissions: [], passwordChangeRequired: false, features: {} });
  });
});

describe('password policy (client mirror)', () => {
  it('accepts a compliant password', () => {
    expect(isPasswordValid('Strong#Passw0rd2026', { username: 'emeliya' })).toBe(true);
  });

  it.each([
    ['Short#1a', 'length'],
    ['a'.repeat(120) + 'A#1' + 'b'.repeat(10), 'length'],
    ['nouppercase#123', 'upper'],
    ['NOLOWERCASE#123', 'lower'],
    ['NoDigits#Here!!', 'digit'],
    ['NoSymbols123Here', 'symbol'],
    ['xxEMELIYA#2026xx', 'username'],
  ])('%j fails rule %s', (pw, ruleId) => {
    const rules = evaluatePassword(pw, { username: 'emeliya' });
    expect(rules.find((r) => r.id === ruleId).ok).toBe(false);
  });

  it('username pattern', () => {
    expect(USERNAME_PATTERN.test('abebe.b_2-x')).toBe(true);
    expect(USERNAME_PATTERN.test('ab')).toBe(false);
    expect(USERNAME_PATTERN.test('abebe bikila')).toBe(false);
    expect(USERNAME_PATTERN.test('<script>')).toBe(false);
  });
});
