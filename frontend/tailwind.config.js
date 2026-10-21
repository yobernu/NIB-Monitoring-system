/** @type {import('tailwindcss').Config} */
export default {
  content: [
    "./index.html",
    "./src/**/*.{js,ts,jsx,tsx}",
  ],
  theme: {
    extend: {
      colors: {
        nib: {
          crimson: '#990000',
          crimsonDark: '#660000',
          maroon: '#800000',
          crimsonHover: '#B30000',
          gold: '#D4AF37',
          goldHover: '#E5C158',
          goldDark: '#AA820A',
          goldLight: '#FDF6E2',
          dark: '#0B1120',
          surface: '#0E1726',
          card: '#131D31',
          cardBorder: '#22314E',
          accent: '#10B981'
        }
      }
    },
  },
  plugins: [],
}
