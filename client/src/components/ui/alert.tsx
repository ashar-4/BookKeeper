import type { ReactNode } from 'react';
import { cva, type VariantProps } from 'class-variance-authority';
import { AlertTriangle, CheckCircle2, CircleAlert } from 'lucide-react';
import { cn } from '../../lib/utils';

const alertVariants = cva('flex gap-2.5 rounded-lg border px-3 py-2.5 text-[13px] leading-relaxed', {
  variants: {
    variant: {
      destructive: 'border-destructive/25 bg-destructive/[0.07] text-destructive',
      warning: 'border-warning/25 bg-warning/[0.07] text-warning',
      success: 'border-success/25 bg-success/[0.07] text-success',
    },
  },
  defaultVariants: { variant: 'destructive' },
});

const ICONS = { destructive: CircleAlert, warning: AlertTriangle, success: CheckCircle2 };

export function Alert({
  variant,
  className,
  children,
}: VariantProps<typeof alertVariants> & { className?: string; children: ReactNode }) {
  const Icon = ICONS[variant ?? 'destructive'];
  return (
    <div role="alert" className={cn(alertVariants({ variant }), className)}>
      <Icon className="mt-0.5 size-4 shrink-0" />
      <div className="min-w-0 flex-1">{children}</div>
    </div>
  );
}

export function EmptyState({ children }: { children: ReactNode }) {
  return (
    <div className="rounded-lg border border-dashed border-input px-4 py-10 text-center text-[13px] text-muted-foreground">
      {children}
    </div>
  );
}
