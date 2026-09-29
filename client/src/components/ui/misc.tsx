import type { ReactNode } from 'react';
import { Loader2 } from 'lucide-react';
import { cn } from '../../lib/utils';

export function LogoMark({ className }: { className?: string }) {
  return (
    <span
      className={cn(
        'flex size-6 shrink-0 items-center justify-center rounded-md bg-primary text-primary-foreground shadow-[inset_0_1px_0_0_rgba(255,255,255,0.2)]',
        className
      )}
      aria-hidden
    >
      <svg viewBox="0 0 16 16" className="size-3.5" fill="none" stroke="currentColor" strokeWidth="1.75">
        <path d="M3 4.5h10M3 8h10M3 11.5h6" strokeLinecap="round" />
      </svg>
    </span>
  );
}

export function Loading({ label = 'Loading' }: { label?: string }) {
  return (
    <div className="flex items-center justify-center gap-2 py-16 text-[13px] text-muted-foreground">
      <Loader2 className="size-4 animate-spin" />
      {label}
    </div>
  );
}

export function SectionTitle({ children, count }: { children: ReactNode; count?: number }) {
  return (
    <h2 className="flex items-center gap-2 px-1 text-sm font-medium tracking-[-0.01em]">
      {children}
      {count !== undefined && count > 0 && (
        <span className="rounded-full bg-muted px-1.5 font-mono text-[11px] leading-[18px] text-muted-foreground tabular-nums">
          {count}
        </span>
      )}
    </h2>
  );
}

export function AuthShell({ title, subtitle, children }: { title: string; subtitle: string; children: ReactNode }) {
  return (
    <div className="relative flex min-h-dvh items-center justify-center overflow-hidden px-4 py-12">
      <div
        aria-hidden
        className="pointer-events-none absolute inset-0 [background-image:linear-gradient(var(--border)_1px,transparent_1px),linear-gradient(90deg,var(--border)_1px,transparent_1px)] [background-size:48px_48px] [mask-image:radial-gradient(ellipse_at_center,black_10%,transparent_65%)]"
      />
      <div
        aria-hidden
        className="pointer-events-none absolute top-0 left-1/2 h-72 w-[36rem] -translate-x-1/2 -translate-y-1/2 rounded-full bg-brand/15 blur-3xl"
      />
      <div className="relative w-full max-w-[360px]">
        <div className="mb-6 flex flex-col items-center gap-3 text-center">
          <LogoMark className="size-9 rounded-lg [&_svg]:size-5" />
          <div>
            <h1 className="text-lg font-semibold tracking-[-0.02em]">{title}</h1>
            <p className="mt-1 text-[13px] text-muted-foreground">{subtitle}</p>
          </div>
        </div>
        {children}
      </div>
    </div>
  );
}
