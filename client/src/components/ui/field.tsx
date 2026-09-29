import type { ReactNode } from 'react';
import { cn } from '../../lib/utils';

interface FieldProps {
  label: ReactNode;
  hint?: ReactNode;
  className?: string;
  children: ReactNode;
}

export function Field({ label, hint, className, children }: FieldProps) {
  return (
    <label className={cn('flex min-w-0 flex-1 flex-col gap-1.5', className)}>
      <span className="text-xs font-medium text-muted-foreground">{label}</span>
      {children}
      {hint && <span className="text-xs text-subtle-foreground">{hint}</span>}
    </label>
  );
}

export function FieldRow({ className, children }: { className?: string; children: ReactNode }) {
  return <div className={cn('flex flex-col gap-3 sm:flex-row sm:gap-4', className)}>{children}</div>;
}
