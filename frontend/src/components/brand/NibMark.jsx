import React from 'react';

/**
 * Compact Nib emblem (brown dome, white zigzag, gold disc) for small sizes where the full
 * logo artwork (src/assets/nib-official-logo.png) would be illegible.
 */
export default function NibMark({ className = 'h-9 w-9', title = 'Nib International Bank' }) {
  return (
    <svg viewBox="0 0 40 40" className={className} role="img" aria-label={title}>
      <circle cx="20" cy="20" r="19" fill="#F2A900" />
      <path d="M1 20a19 19 0 0 1 38 0h-6.5l-5.5-7-6 9-6-9-5.5 7z" fill="#6B3410" />
      <path d="M6.5 20l5.5-7 6 9 6-9 5.5 7" fill="none" stroke="#fff" strokeWidth="2.2" strokeLinejoin="round" strokeLinecap="round" />
    </svg>
  );
}
