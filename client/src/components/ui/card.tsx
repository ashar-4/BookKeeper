import type { HTMLAttributes, MouseEvent, ReactNode } from 'react';
import { cn } from '../../lib/utils';

type CardProps = HTMLAttributes<HTMLDivElement> & { as?: 'div' | 'section' | 'form' };

const trackPointer = (e: MouseEvent<HTMLElement>) => {
  const el = e.currentTarget;
  const rect = el.getBoundingClientRect();
  el.style.setProperty('--mx', `${e.clientX - rect.left}px`);
  el.style.setProperty('--my', `${e.clientY - rect.top}px`);
};

export function Card({ as = 'div', className, onMouseMove, ...props }: CardProps) {
  const Component = as as 'div';
  return (
    <Component
      className={cn('spotlight rounded-xl border border-border bg-card', className)}
      onMouseMove={(e) => {
        trackPointer(e);
        onMouseMove?.(e);
      }}
      {...props}
    />
  );
}

interface CardHeaderProps {
  title: ReactNode;
  description?: ReactNode;
  action?: ReactNode;
  className?: string;
}

export function CardHeader({ title, description, action, className }: CardHeaderProps) {
  return (
    <div className={cn('flex items-start justify-between gap-4 px-5 pt-5', className)}>
      <div className="flex min-w-0 flex-col gap-1">
        <h2 className="text-sm font-medium tracking-[-0.01em] text-foreground">{title}</h2>
        {description && <p className="text-[13px] leading-relaxed text-muted-foreground">{description}</p>}
      </div>
      {action && <div className="flex shrink-0 items-center gap-2">{action}</div>}
    </div>
  );
}

export function CardContent({ className, ...props }: HTMLAttributes<HTMLDivElement>) {
  return <div className={cn('p-5', className)} {...props} />;
}

export function CardFooter({ className, ...props }: HTMLAttributes<HTMLDivElement>) {
  return (
    <div
      className={cn(
        'flex items-center gap-2 rounded-b-xl border-t border-border bg-muted/40 px-5 py-3 dark:bg-white/[0.015]',
        className
      )}
      {...props}
    />
  );
}
