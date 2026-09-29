// CSS custom properties so charts follow the dark/light theme toggle instead
// of being hardcoded to dark-theme colors (SVG/recharts styles support var()).
export const chartTextColor = 'var(--muted-foreground)';
export const chartGridColor = 'var(--border)';
export const chartBarColor = 'var(--brand)';
export const chartCursorColor = 'var(--accent)';

export const tooltipStyle = {
  contentStyle: {
    background: 'var(--popover)',
    border: '1px solid var(--input)',
    borderRadius: 8,
    color: 'var(--foreground)',
    fontSize: 12,
    padding: '8px 10px',
    boxShadow: '0 8px 24px rgba(0,0,0,0.25)',
  },
  labelStyle: { color: 'var(--muted-foreground)', marginBottom: 2 },
  itemStyle: { color: 'var(--foreground)', fontVariantNumeric: 'tabular-nums' },
};

export const legendStyle = {
  iconType: 'circle' as const,
  iconSize: 8,
  wrapperStyle: { color: chartTextColor, fontSize: 12 },
};
