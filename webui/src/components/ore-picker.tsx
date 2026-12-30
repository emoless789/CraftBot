import { OreIcon } from "@/components/ore-icon"
import { Checkbox } from "@/components/ui/checkbox"
import { oreName, shortOreName } from "@/lib/bot"
import { useI18n } from "@/lib/i18n"
import type { OreInfo } from "@/lib/types"
import { cn } from "@/lib/utils"

/**
 * 矿石多选：每项是一行复选框 + 矿石贴图 + 名字，整行可点。
 * 选中高亮与动效对齐 douyin-spark 的候选选择卡：未选中为透明描边 + 浅灰底，悬停薄荷淡底；
 * 选中为 teal 半透明描边 + 薄荷淡底，黑白复选框，仅 transition-colors。
 */
export function OrePicker({
  ores,
  selected,
  onToggle,
  compact = false,
}: {
  ores: OreInfo[]
  selected: ReadonlySet<string>
  onToggle: (id: string) => void
  compact?: boolean
}) {
  const { t, locale } = useI18n()

  // 10 种矿石只排 2 列或 5 列，每行都排满；是否 5 列取决于卡片实际可用宽度而不是窗口宽度，
  // 否则窗口略窄于 xl 断点时 3 列会剩最后一项单独一行。
  // 网格最大宽度限制在 3xl：宽屏下每一项约 150px，不会被拉成横跨整张卡片的长条。
  return (
    <div className="@container w-full">
      <div
        role="group"
        className="grid max-w-3xl grid-cols-2 gap-2 @min-[720px]:grid-cols-5"
      >
        {ores.map((ore) => {
          const checked = selected.has(ore.id)
          return (
            <label
              key={ore.id}
              title={oreName(t, ore)}
              className={cn(
                "flex min-w-0 cursor-pointer items-center gap-2 rounded-lg border px-2.5 text-sm font-medium whitespace-nowrap text-foreground transition-colors duration-150 ease-out outline-none select-none",
                "has-focus-visible:ring-2 has-focus-visible:ring-ring/35",
                checked
                  ? "border-brand-teal/50 bg-accent"
                  : "border-transparent bg-muted/50 hover:bg-accent/70",
                compact ? "h-8" : "h-9",
              )}
            >
              <Checkbox checked={checked} onCheckedChange={() => onToggle(ore.id)} />
              <OreIcon id={ore.id} />
              <span className="min-w-0 flex-1 truncate">{shortOreName(t, locale, ore)}</span>
            </label>
          )
        })}
      </div>
    </div>
  )
}
