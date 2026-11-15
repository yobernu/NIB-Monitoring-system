import React, { useId } from 'react';
import { Card, SearchInput, SegmentedControl, Select, Switch } from '../ui';
import { BUSINESS_ONLY_HINT, LEVEL_OPTIONS, MODE_OPTIONS, SEARCH_IN_OPTIONS, searchInOption } from './logFormat';

/**
 * Log filter toolbar. Fully controlled: every change is reported through `onFilterChange(key, value)`.
 * (The search request itself is debounced by useLogQuery, so typing stays responsive.)
 */
export default function LogFilters({ filters = {}, serverNames = [], onFilterChange }) {
  const hintId = useId();
  const businessHintId = useId();
  const currentServer = filters.serverName || 'ALL';
  const searchIn = searchInOption(filters.searchIn);

  return (
    <Card padded={false} className="p-4">
      <div className="flex flex-wrap items-center gap-3">
        <SegmentedControl
          label="Mode"
          value={filters.mode || 'ALL'}
          onChange={(v) => onFilterChange('mode', v)}
          options={MODE_OPTIONS}
        />
        <Switch
          label="Business transactions only"
          describedBy={businessHintId}
          title={BUSINESS_ONLY_HINT}
          checked={!!filters.businessOnly}
          onChange={(checked) => onFilterChange('businessOnly', checked)}
        />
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
        <p id={hintId} className="lg:ml-auto lg:text-right">
          {searchIn.hint}
        </p>
      </div>
    </Card>
  );
}
