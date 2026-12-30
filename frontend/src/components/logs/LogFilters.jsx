import React, { useId } from 'react';
import { Button, Card, Input, SearchInput, SegmentedControl, Select, Switch } from '../ui';
import { BUSINESS_ONLY_HINT, LEVEL_OPTIONS, MODE_OPTIONS, SEARCH_IN_OPTIONS, searchInOption } from './logFormat';

/**
 * Log filter toolbar. Fully controlled: every change is reported through `onFilterChange(key, value)`.
 * (The search request itself is debounced by useLogQuery, so typing stays responsive.)
 */
export default function LogFilters({ filters = {}, serverNames = [], channels = [], onFilterChange }) {
  const hintId = useId();
  const businessHintId = useId();
  const rangeHintId = useId();
  const currentServer = filters.serverName || 'ALL';
  const searchIn = searchInOption(filters.searchIn);
  const mode = filters.mode || 'ALL';
  const from = filters.from || '';
  const to = filters.to || '';
  // Live telemetry is what is arriving now, so a date range has nothing to narrow there: the range belongs to
  // All and History. It is hidden rather than disabled in Online mode, and cleared when the mode is switched,
  // so a range can never go on filtering the page from behind a control nobody can see.
  const datesApply = mode !== 'ONLINE';
  // Both are yyyy-mm-dd, so comparing the strings compares the dates
  const rangeBackwards = datesApply && !!from && !!to && from > to;

  const changeMode = (value) => {
    onFilterChange('mode', value);
    if (value === 'ONLINE') {
      if (from) onFilterChange('from', '');
      if (to) onFilterChange('to', '');
    }
  };

  return (
    <Card padded={false} className="p-4">
      <div className="flex flex-wrap items-center gap-3">
        <SegmentedControl
          label="Mode"
          value={mode}
          onChange={changeMode}
          options={MODE_OPTIONS}
        />
        <Switch
          label="Business transactions only"
          describedBy={businessHintId}
          title={BUSINESS_ONLY_HINT}
          checked={!!filters.businessOnly}
          onChange={(checked) => onFilterChange('businessOnly', checked)}
        />
        {datesApply && (
          <div className="flex items-center gap-2">
            <span className="text-xs font-medium text-muted" aria-hidden="true">Dates</span>
            <Input
              type="date"
              aria-label="From date"
              aria-describedby={rangeBackwards ? rangeHintId : undefined}
              aria-invalid={rangeBackwards || undefined}
              size="sm"
              className="w-[8.75rem]"
              value={from}
              max={to || undefined}
              onChange={(e) => onFilterChange('from', e.target.value)}
            />
            <span className="text-xs text-subtle" aria-hidden="true">to</span>
            <Input
              type="date"
              aria-label="To date"
              aria-describedby={rangeBackwards ? rangeHintId : undefined}
              aria-invalid={rangeBackwards || undefined}
              size="sm"
              className="w-[8.75rem]"
              value={to}
              min={from || undefined}
              onChange={(e) => onFilterChange('to', e.target.value)}
            />
            {(from || to) && (
              <Button
                variant="ghost"
                size="sm"
                onClick={() => {
                  onFilterChange('from', '');
                  onFilterChange('to', '');
                }}
              >
                Clear dates
              </Button>
            )}
          </div>
        )}
        <div className="flex flex-1 flex-wrap items-center gap-3 min-w-0 lg:justify-end">
          <Select
            aria-label="Server"
            size="sm"
            className="w-full sm:w-52"
            value={currentServer}
            onChange={(e) => onFilterChange('serverName', e.target.value)}
          >
            <option value="ALL">All servers</option>
            {serverNames.map((name) => (
              <option key={name} value={name}>{name}</option>
            ))}
          </Select>
          {channels.length > 0 && (
            <Select
              aria-label="Channel"
              size="sm"
              className="w-full sm:w-44"
              value={filters.channel || 'ALL'}
              onChange={(e) => onFilterChange('channel', e.target.value)}
            >
              <option value="ALL">All channels</option>
              {channels.map((code) => (
                <option key={code} value={code}>{code.replace(/_/g, ' ')}</option>
              ))}
            </Select>
          )}
          <Select
            aria-label="Level"
            size="sm"
            className="w-full sm:w-36"
            value={filters.logLevel || 'ALL'}
            onChange={(e) => onFilterChange('logLevel', e.target.value)}
          >
            {LEVEL_OPTIONS.map((o) => (
              <option key={o.value} value={o.value}>{o.label}</option>
            ))}
          </Select>
          <div className="flex w-full sm:w-auto items-center gap-2">
            <Select
              aria-label="Search in"
              size="sm"
              className="w-40 shrink-0"
              value={searchIn.value}
              onChange={(e) => onFilterChange('searchIn', e.target.value)}
            >
              {SEARCH_IN_OPTIONS.map((o) => (
                <option key={o.value} value={o.value}>{o.label}</option>
              ))}
            </Select>
            <SearchInput
              aria-label="Search logs"
              aria-describedby={hintId}
              size="sm"
              className="min-w-0 flex-1 sm:w-64 sm:flex-none"
              placeholder={searchIn.placeholder}
              value={filters.search || ''}
              maxLength={200}
              onChange={(e) => onFilterChange('search', e.target.value)}
            />
          </div>
        </div>
      </div>
      <div className="mt-2 flex flex-wrap justify-between gap-x-6 gap-y-1 text-xs text-muted">
        <p id={businessHintId} className={filters.businessOnly ? '' : 'sr-only'}>
          {BUSINESS_ONLY_HINT}
        </p>
        {rangeBackwards && (
          <p id={rangeHintId} className="text-danger" role="alert">
            The first date is after the second, so nothing can match. Swap them to see that range.
          </p>
        )}
        <p id={hintId} className="lg:ml-auto lg:text-right">
          {searchIn.hint}
        </p>
      </div>
    </Card>
  );
}



// dates