// CSS custom properties so charts follow the dark/light theme toggle instead
// of being hardcoded to dark-theme colors (SVG/recharts styles support var()).
export const chartTextColor = 'var(--text-secondary)';
export const chartGridColor = 'var(--border)';

export const tooltipStyle = {
  contentStyle: {
    background: 'var(--surface-2)',
    border: '1px solid var(--border-strong)',
    borderRadius: 8,
    color: 'var(--text)',
  },
  labelStyle: { color: 'var(--text)' },
  itemStyle: { color: 'var(--text)' },
};

export const legendStyle = {
  wrapperStyle: { color: chartTextColor, fontSize: 13 },
};
