import type { HTMLAttributes } from 'react';
import { cva, type VariantProps } from 'class-variance-authority';
import { cn } from '../../lib/utils';

const badgeVariants = cva(
  'inline-flex items-center gap-1.5 rounded-full border px-2 py-0.5 text-[11px] leading-4 font-medium whitespace-nowrap',
  {
    variants: {
      variant: {
        outline: 'border-input text-muted-foreground',
        warning: 'border-warning/30 bg-warning/10 text-warning',
        brand: 'border-brand/30 bg-brand/10 text-brand',
      },
    },
    defaultVariants: { variant: 'outline' },
  }
);

export function Badge({
  className,
  variant,
  ...props
}: HTMLAttributes<HTMLSpanElement> & VariantProps<typeof badgeVariants>) {
  return <span className={cn(badgeVariants({ variant }), className)} {...props} />;
}

export function ColorDot({ color, className }: { color: string; className?: string }) {
  return (
    <span
      className={cn('inline-block size-2 shrink-0 rounded-full ring-1 ring-black/10 ring-inset dark:ring-white/10', className)}
      style={{ backgroundColor: color }}
    />
  );
}

export function CategoryBadge({ name, color }: { name: string; color?: string | null }) {
  return (
    <Badge className="text-foreground/90">
      <ColorDot color={color || '#6b7280'} />
      {name}
    </Badge>
  );
}

export function RoleBadge({ role }: { role: string }) {
  return (
    <Badge variant={role === 'owner' ? 'warning' : 'outline'} className="capitalize">
      {role}
    </Badge>
  );
}
