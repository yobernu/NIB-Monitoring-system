import React from 'react';

/**
 * Official Nib Bank Golden Honey Bee Brand Mark
 * Official corporate emblem of Nib International Bank (S.C.)
 */
export default function BeeLogo({ className = "w-9 h-9", animated = false }) {
  return (
    <div className={`relative flex items-center justify-center ${className}`}>
      {/* Ambient radial glow */}
      {animated && (
        <div className="absolute inset-0 rounded-full bg-[#D4AF37]/20 blur-sm scale-110 animate-pulse pointer-events-none" />
      )}
      
      <svg
        viewBox="0 0 64 64"
        fill="none"
        xmlns="http://www.w3.org/2000/svg"
        className="w-full h-full filter drop-shadow-[0_2px_6px_rgba(212,175,55,0.45)]"
      >
        <defs>
          {/* Radial Aura */}
          <radialGradient id="beeAura" cx="50%" cy="50%" r="50%">
            <stop offset="0%" stopColor="#D4AF37" stopOpacity="0.4" />
            <stop offset="100%" stopColor="#990000" stopOpacity="0" />
          </radialGradient>

          {/* Left Wing Gradient (Iridescent Translucent) */}
          <linearGradient id="wingGradLeft" x1="0%" y1="0%" x2="100%" y2="100%">
            <stop offset="0%" stopColor="#FFFFFF" stopOpacity="0.85" />
            <stop offset="40%" stopColor="#FEF9C3" stopOpacity="0.65" />
            <stop offset="85%" stopColor="#BAE6FD" stopOpacity="0.4" />
            <stop offset="100%" stopColor="#D4AF37" stopOpacity="0.3" />
          </linearGradient>

          {/* Right Wing Gradient */}
          <linearGradient id="wingGradRight" x1="100%" y1="0%" x2="0%" y2="100%">
            <stop offset="0%" stopColor="#FFFFFF" stopOpacity="0.85" />
            <stop offset="40%" stopColor="#FEF9C3" stopOpacity="0.65" />
            <stop offset="85%" stopColor="#BAE6FD" stopOpacity="0.4" />
            <stop offset="100%" stopColor="#D4AF37" stopOpacity="0.3" />
          </linearGradient>

          {/* Thorax Gradient (Furry Amber/Bronze) */}
          <linearGradient id="thoraxGrad" x1="0%" y1="0%" x2="100%" y2="100%">
            <stop offset="0%" stopColor="#F59E0B" />
            <stop offset="30%" stopColor="#D97706" />
            <stop offset="70%" stopColor="#92400E" />
            <stop offset="100%" stopColor="#451A03" />
          </linearGradient>

          {/* Abdomen Gradient (Golden Honey Amber) */}
          <linearGradient id="abdomenGrad" x1="0%" y1="0%" x2="0%" y2="100%">
            <stop offset="0%" stopColor="#FDE047" />
            <stop offset="25%" stopColor="#F59E0B" />
            <stop offset="60%" stopColor="#D97706" />
            <stop offset="100%" stopColor="#78350F" />
          </linearGradient>
        </defs>

        {/* Ambient Glow */}
        <circle cx="32" cy="32" r="26" fill="url(#beeAura)" />

        {/* --- WINGS (Layered Behind Legs & Body) --- */}
        <g opacity="0.88">
          {/* Left Forewing */}
          <path
            d="M26 27 C14 11, 3 14, 7 24 C11 33, 23 31, 26 27 Z"
            fill="url(#wingGradLeft)"
            stroke="#D4AF37"
            strokeWidth="0.8"
          />
          {/* Left Forewing Veins */}
          <path d="M9 22 C15 20, 21 24, 25 27" stroke="#FFFFFF" strokeWidth="0.5" strokeOpacity="0.7" />
          <path d="M14 17 C17 21, 22 25, 25 27" stroke="#E5C158" strokeWidth="0.4" strokeOpacity="0.6" />

          {/* Left Hindwing */}
          <path
            d="M25 30 C15 28, 9 37, 15 41 C21 44, 25 35, 25 30 Z"
            fill="url(#wingGradLeft)"
            stroke="#D4AF37"
            strokeWidth="0.6"
          />

          {/* Right Forewing */}
          <path
            d="M38 27 C50 11, 61 14, 57 24 C53 33, 41 31, 38 27 Z"
            fill="url(#wingGradRight)"
            stroke="#D4AF37"
            strokeWidth="0.8"
          />
          {/* Right Forewing Veins */}
          <path d="M55 22 C49 20, 43 24, 39 27" stroke="#FFFFFF" strokeWidth="0.5" strokeOpacity="0.7" />
          <path d="M50 17 C47 21, 42 25, 39 27" stroke="#E5C158" strokeWidth="0.4" strokeOpacity="0.6" />

          {/* Right Hindwing */}
          <path
            d="M39 30 C49 28, 55 37, 49 41 C43 44, 39 35, 39 30 Z"
            fill="url(#wingGradRight)"
            stroke="#D4AF37"
            strokeWidth="0.6"
          />
        </g>

        {/* --- LEGS --- */}
        <g stroke="#2C1802" strokeWidth="1.2" strokeLinecap="round" strokeLinejoin="round">
          {/* Front Legs */}
          <path d="M28 26 L22 23 L18 26" />
          <path d="M36 26 L42 23 L46 26" />
          {/* Middle Legs */}
          <path d="M27 33 L19 34 L16 39" />
          <path d="M37 33 L45 34 L48 39" />
          {/* Hind Legs */}
          <path d="M28 39 L22 44 L19 51" />
          <path d="M36 39 L42 44 L45 51" />
        </g>

        {/* --- ANTENNAE --- */}
        <path d="M30 15 C28 9, 23 8, 20 9" stroke="#1A1105" strokeWidth="1.3" strokeLinecap="round" />
        <path d="M34 15 C36 9, 41 8, 44 9" stroke="#1A1105" strokeWidth="1.3" strokeLinecap="round" />
        <circle cx="20" cy="9" r="1.1" fill="#D4AF37" />
        <circle cx="44" cy="9" r="1.1" fill="#D4AF37" />

        {/* --- ABDOMEN (Segmented Body) --- */}
        {/* Base Abdomen Shape */}
        <path
          d="M26.5 34 C26.5 45, 30.5 56, 32 58.5 C33.5 56, 37.5 45, 37.5 34 Z"
          fill="url(#abdomenGrad)"
          stroke="#78350F"
          strokeWidth="0.6"
        />

        {/* Realistic Black/Espresso Bands */}
        {/* Stripe 1 */}
        <path d="M27 37 Q32 39.5 37 37" stroke="#180C02" strokeWidth="2.4" strokeLinecap="round" />
        {/* Stripe 2 */}
        <path d="M27.8 42 Q32 44.5 36.2 42" stroke="#180C02" strokeWidth="2.4" strokeLinecap="round" />
        {/* Stripe 3 */}
        <path d="M29 47 Q32 49.5 35 47" stroke="#180C02" strokeWidth="2.2" strokeLinecap="round" />
        {/* Stripe 4 */}
        <path d="M30.4 52 Q32 54 33.6 52" stroke="#180C02" strokeWidth="1.8" strokeLinecap="round" />

        {/* Stinger */}
        <path d="M32 58.5 L32 61" stroke="#140A00" strokeWidth="1.2" strokeLinecap="round" />

        {/* --- THORAX (Center Furry Section) --- */}
        <ellipse cx="32" cy="27" rx="6.5" ry="7.5" fill="url(#thoraxGrad)" stroke="#581C87" strokeWidth="0.3" />
        {/* Fur texture highlight */}
        <ellipse cx="32" cy="25.5" rx="4.2" ry="4" fill="#FDE047" opacity="0.35" />
        <path d="M30 24 Q32 25 34 24" stroke="#FDE047" strokeWidth="0.8" opacity="0.6" />

        {/* --- HEAD --- */}
        <ellipse cx="32" cy="17.5" rx="4.5" ry="3.8" fill="#1C110A" />

        {/* Compound Eyes (Lensed Amber/Brown) */}
        <ellipse
          cx="29"
          cy="17"
          rx="1.4"
          ry="2.3"
          transform="rotate(-18 29 17)"
          fill="#451A03"
          stroke="#D4AF37"
          strokeWidth="0.4"
        />
        <ellipse
          cx="35"
          cy="17"
          rx="1.4"
          ry="2.3"
          transform="rotate(18 35 17)"
          fill="#451A03"
          stroke="#D4AF37"
          strokeWidth="0.4"
        />
        <circle cx="28.7" cy="16.5" r="0.4" fill="#FEF08A" />
        <circle cx="34.7" cy="16.5" r="0.4" fill="#FEF08A" />
      </svg>
    </div>
  );
}
