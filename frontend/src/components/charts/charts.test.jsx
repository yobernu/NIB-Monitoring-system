import { describe, it, expect } from 'vitest';
import { render, screen } from '@testing-library/react';
import LogTrendChart from './LogTrendChart';
import OutcomeDonut from './OutcomeDonut';
import LatencySparkline from './LatencySparkline';
import { bucketLabel, bucketLongLabel } from './chartUtils';

const hourly = [
  { bucketStart: '2026-11-07T09:00:00', info: 10, warn: 2, error: 1, critical: 0, total: 13 },
  { bucketStart: '2026-11-07T10:00:00', info: 4, warn: 0, error: 0, critical: 1, total: 5 },
];

describe('bucket labels', () => {
  it('formats hourly and daily buckets without timezone shifts', () => {
    expect(bucketLabel('2026-11-07T09:00:00', 'HOUR')).toBe('09:00');
    expect(bucketLabel('2026-11-07T00:00:00', 'DAY')).toBe('Nov 7');
    expect(bucketLongLabel('2026-11-07T09:00:00', 'HOUR')).toBe('Nov 7, 09:00');
    expect(bucketLabel('garbage', 'DAY')).toBe('garbage');
    expect(bucketLabel(null, 'DAY')).toBe('');
  });
});

describe('LogTrendChart', () => {
  it('shows the empty state when every bucket is zero', () => {
    render(<LogTrendChart points={[{ bucketStart: '2026-11-07T09:00:00', info: 0, warn: 0, error: 0, critical: 0, total: 0 }]} />);
    expect(screen.getByText('No activity in this range')).toBeInTheDocument();
  });

  it('shows the empty state for a missing series', () => {
    render(<LogTrendChart points={undefined} />);
    expect(screen.getByText('No activity in this range')).toBeInTheDocument();
  });

  it('shows a loading placeholder while the first response is pending', () => {
    render(<LogTrendChart points={[]} loading />);
    expect(screen.getByRole('status', { name: /loading log volume/i })).toBeInTheDocument();
  });

  it('renders an accessible figure with a per-bucket data table', () => {
    render(<LogTrendChart points={hourly} bucket="HOUR" />);
    expect(screen.getByRole('figure', { name: /18 events in total/i })).toBeInTheDocument();
    const table = screen.getByRole('table', { name: 'Log events per hour' });
    expect(table).toHaveTextContent('Nov 7, 09:00');
    expect(screen.getByRole('row', { name: /Nov 7, 09:00 10 2 1 0 13/ })).toBeInTheDocument();
  });
});

describe('OutcomeDonut', () => {
  it('lists counts and shares, with the total in the centre', () => {
    render(<OutcomeDonut success={150} failed={40} inProgress={10} />);
    expect(screen.getByText('200')).toBeInTheDocument();
    expect(screen.getByText('Successful').closest('li')).toHaveTextContent('150 · 75.0%');
    expect(screen.getByText('Failed').closest('li')).toHaveTextContent('40 · 20.0%');
    expect(screen.getByText('In progress').closest('li')).toHaveTextContent('10 · 5.0%');
    expect(screen.getByRole('figure', { name: /Successful 150 \(75\.0%\)/ })).toBeInTheDocument();
  });

  it('shows an empty state with no transactions and tolerates bad input', () => {
    const { container } = render(<OutcomeDonut success={undefined} failed="x" inProgress={null} />);
    expect(screen.getByText('No transactions yet')).toBeInTheDocument();
    expect(container.textContent).not.toMatch(/NaN/);
  });
});

describe('LatencySparkline', () => {
  it('reports latest and peak latency of non-empty buckets', () => {
    render(
      <LatencySparkline
        points={[
          { bucketStart: '2026-11-07T08:00:00', total: 0, avgLatencyMs: 0 },
          { bucketStart: '2026-11-07T09:00:00', total: 3, avgLatencyMs: 812.44 },
          { bucketStart: '2026-11-07T10:00:00', total: 2, avgLatencyMs: 420 },
        ]}
      />
    );
    const figure = screen.getByRole('figure', { name: /avg latency trend/i });
    expect(figure).toHaveTextContent('latest 420 ms');
    expect(figure).toHaveTextContent('peak 812.4 ms');
  });

  it('explains when there are no samples', () => {
    render(<LatencySparkline points={[]} />);
    expect(screen.getByText(/no latency samples/i)).toBeInTheDocument();
  });
});
