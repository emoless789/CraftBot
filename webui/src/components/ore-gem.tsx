import { oreColor } from "@/lib/bot"
import { cn } from "@/lib/utils"

/** 矿石颜色标记：一个纯色小圆点。 */
export function OreGem({ id, className }: { id: string; className?: string }) {
  return (
    <span
      aria-hidden
      className={cn("size-2.5 shrink-0 rounded-full", className)}
      style={{ backgroundColor: oreColor(id) }}
    />
  )
}
