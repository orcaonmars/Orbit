import Chart from 'chart.js/auto';

const colors = getComputedStyle(document.documentElement);
Chart.defaults.color = colors.getPropertyValue('--text');
Chart.defaults.borderColor = colors.getPropertyValue('--line');
Chart.defaults.font.family = 'system-ui, sans-serif';
Object.assign(globalThis, { Chart });
