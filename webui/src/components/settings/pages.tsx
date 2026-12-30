import { useState, type FormEvent, type ReactNode } from "react"
import { Plus, RefreshCw, Save, Trash2, X } from "lucide-react"
import { AnimatePresence, motion } from "motion/react"

import { Collapse, EASE_OUT, SPRING_POP } from "@/components/motion"
import { OrePicker } from "@/components/ore-picker"
import {
  DamageActionControl,
  DropModeControl,
  InfoRow,
  SliderField,
  StrategyControl,
  SwitchField,
} from "@/components/settings/fields"
import { isDefaultConfig, useSettings } from "@/components/settings/context"
import { Badge } from "@/components/ui/badge"
import { Button } from "@/components/ui/button"
import { Card, CardAction, CardContent, CardDescription, CardFooter, CardHeader, CardTitle } from "@/components/ui/card"
import { Input } from "@/components/ui/input"
import { Label } from "@/components/ui/label"
import { api } from "@/lib/api"
import { COMMON_JUNK_ITEMS, errorMessage, fileName, normalizeItemId, shortItemId } from "@/lib/bot"
import { useI18n } from "@/lib/i18n"
import { toast } from "@/lib/toast"
import { cn } from "@/lib/utils"

const EXPLORE_PRESETS = [64, 256, 512, 1024, 2048, 4096, 10000]

/** 每个设置页共用的卡片外壳：标题、未保存徽章和底部保存栏。 */
function SettingsShell({
  title,
  description,
  children,
}: {
  title: string
  description: string
  children: ReactNode
}) {
  const { t } = useI18n()
  const { snapshot, draft, dirty, saving, resetToDefaults, discard, save } = useSettings()

  return (
    <Card>
      <CardHeader>
        <CardTitle className="text-[15px]">{title}</CardTitle>
        <CardDescription>
          {description} {t("settings.savedTo", { file: fileName(snapshot.configPath) })}
        </CardDescription>
        <CardAction>
          <AnimatePresence initial={false}>
            {dirty && (
              <motion.span
                key="unsaved"
                initial={{ opacity: 0, scale: 0.75, y: -4 }}
                animate={{ opacity: 1, scale: 1, y: 0 }}
                exit={{ opacity: 0, scale: 0.75, y: -4 }}
                transition={SPRING_POP}
              >
                <Badge tone="warning">{t("settings.unsaved")}</Badge>
              </motion.span>
            )}
          </AnimatePresence>
        </CardAction>
      </CardHeader>

      <CardContent>{children}</CardContent>

      <CardFooter className="flex-wrap justify-between gap-2 border-t border-border">
        <span className="relative flex h-4 items-center overflow-hidden text-xs text-muted-foreground">
          <AnimatePresence mode="popLayout" initial={false}>
            <motion.span
              key={String(dirty)}
              className="flex items-center gap-1.5 whitespace-nowrap"
              initial={{ opacity: 0, y: 10 }}
              animate={{ opacity: 1, y: 0 }}
              exit={{ opacity: 0, y: -10 }}
              transition={{ duration: 0.16, ease: EASE_OUT }}
            >
              <span className={dirty ? "size-1.5 rounded-full bg-warning" : "size-1.5 rounded-full bg-success"} />
              {dirty ? t("settings.unsavedHint") : t("settings.allSaved")}
            </motion.span>
          </AnimatePresence>
        </span>

        <div className="flex flex-wrap items-center gap-2">
          <Button
            type="button"
            variant="secondary"
            size="sm"
            onClick={resetToDefaults}
            disabled={isDefaultConfig(snapshot, draft)}
          >
            {t("settings.defaults")}
          </Button>
          <AnimatePresence initial={false}>
            {dirty && (
              <motion.div
                key="discard"
                className="-mx-0.5 overflow-hidden px-0.5"
                initial={{ opacity: 0, width: 0, scale: 0.9 }}
                animate={{ opacity: 1, width: "auto", scale: 1 }}
                exit={{ opacity: 0, width: 0, scale: 0.9 }}
                transition={{ duration: 0.2, ease: EASE_OUT }}
              >
                <Button type="button" variant="ghost" size="sm" onClick={discard} className="whitespace-nowrap">
                  {t("settings.discard")}
                </Button>
              </motion.div>
            )}
          </AnimatePresence>
          <Button
            type="button"
            variant="brand"
            size="sm"
            onClick={save}
            loading={saving}
            disabled={!dirty || saving}
            iconLeft={<Save />}
          >
            {saving ? t("settings.saving") : t("settings.save")}
          </Button>
        </div>
      </CardFooter>
    </Card>
  )
}

export function MiningSettingsPage() {
  const { t } = useI18n()
  const { snapshot, draft, update, toggleTarget } = useSettings()
  const { limits, ores } = snapshot
  const targetSet = new Set(draft.targets)
  const durabilityPercent = Math.round(draft.minDurabilityPercent * 100)

  return (
    <SettingsShell title={t("settings.mining.title")} description={t("settings.mining.desc")}>
      <div className="space-y-6">
        <div className="space-y-3">
          <div className="space-y-1">
            <div className="flex items-baseline justify-between gap-3">
              <Label>{t("settings.mining.targetOres")}</Label>
              <span className="text-xs tabular-nums text-muted-foreground">
                {t("settings.mining.enabled", { enabled: draft.targets.length, total: ores.length })}
              </span>
            </div>
            <p className="m-0 text-xs leading-5 text-muted-foreground">{t("settings.mining.targetsHint")}</p>
          </div>
          <OrePicker ores={ores} selected={targetSet} onToggle={toggleTarget} compact />
        </div>

        <SwitchField
          label={t("settings.mining.allowBreak")}
          hint={t("settings.mining.allowBreakHint")}
          checked={draft.allowToolBreak}
          onChange={(value) => update("allowToolBreak", value)}
        />

        <Collapse open={!draft.allowToolBreak}>
          <SliderField
            label={t("settings.mining.durability")}
            hint={t("settings.mining.durabilityHint")}
            value={durabilityPercent}
            display={`${durabilityPercent}%`}
            min={0}
            max={Math.round(limits.maxDurabilityPercent)}
            step={1}
            onChange={(value) => update("minDurabilityPercent", value / 100)}
          />
        </Collapse>

        <SwitchField
          label={t("settings.mining.toolSwitch")}
          hint={t("settings.mining.toolSwitchHint")}
          checked={draft.toolSwitch}
          onChange={(value) => update("toolSwitch", value)}
        />

        <SwitchField
          label={t("settings.mining.collectDrops")}
          hint={t("settings.mining.collectDropsHint")}
          checked={draft.collectDrops}
          onChange={(value) => update("collectDrops", value)}
        />
      </div>
    </SettingsShell>
  )
}

export function ExploreSettingsPage() {
  const { t } = useI18n()
  const { snapshot, draft, update } = useSettings()
  const { limits } = snapshot

  return (
    <SettingsShell title={t("settings.explore.title")} description={t("settings.explore.desc")}>
      <div className="space-y-6">
        <SwitchField
          label={t("settings.explore.auto")}
          hint={t("settings.explore.autoHint")}
          checked={draft.autoExplore}
          onChange={(value) => update("autoExplore", value)}
        />

        <Collapse open={draft.autoExplore}>
          <div className="space-y-6">
            <StrategyControl value={draft.exploreStrategy} onChange={(value) => update("exploreStrategy", value)} />

            <SliderField
              label={t("settings.explore.maxDistance")}
              hint={t("settings.explore.maxDistanceHint")}
              value={draft.maxExploreDistance}
              display={t("settings.explore.blocks", { value: draft.maxExploreDistance })}
              min={limits.minExploreDistance}
              max={limits.maxExploreDistance}
              step={8}
              onChange={(value) => update("maxExploreDistance", value)}
              presets={EXPLORE_PRESETS}
            />

            <SwitchField
              label={t("settings.explore.continue")}
              hint={t("settings.explore.continueHint")}
              checked={draft.continueAtExploreLimit}
              onChange={(value) => update("continueAtExploreLimit", value)}
            />
          </div>
        </Collapse>

        <div className="grid gap-3 sm:grid-cols-2">
          <SwitchField
            label={t("settings.explore.bridge")}
            hint={t("settings.explore.bridgeHint")}
            checked={draft.allowBridge}
            onChange={(value) => update("allowBridge", value)}
          />
          <SwitchField
            label={t("settings.explore.pillar")}
            hint={t("settings.explore.pillarHint")}
            checked={draft.allowPillar}
            onChange={(value) => update("allowPillar", value)}
          />
        </div>
      </div>
    </SettingsShell>
  )
}

export function CombatSettingsPage() {
  const { t } = useI18n()
  const { snapshot, draft, update } = useSettings()
  const { limits } = snapshot
  const minHealthPercent = Math.round(draft.minHealthPercent * 100)

  return (
    <SettingsShell title={t("settings.combat.title")} description={t("settings.combat.desc")}>
      <div className="space-y-6">
        <SwitchField
          label={t("settings.combat.autoFight")}
          hint={t("settings.combat.autoFightHint")}
          checked={draft.autoFight}
          onChange={(value) => update("autoFight", value)}
        />

        <Collapse open={draft.autoFight}>
          <SliderField
            label={t("settings.combat.range")}
            hint={t("settings.combat.rangeHint")}
            value={draft.fightRange}
            display={t("settings.explore.blocks", { value: draft.fightRange })}
            min={limits.minFightRange}
            max={limits.maxFightRange}
            step={1}
            onChange={(value) => update("fightRange", value)}
          />
        </Collapse>

        <DamageActionControl
          value={draft.damageAction}
          onChange={(value) => update("damageAction", value)}
        />

        <SliderField
          label={t("settings.combat.minHealth")}
          hint={draft.autoFight ? t("settings.combat.minHealthHintAuto") : t("settings.combat.minHealthHintOff")}
          value={minHealthPercent}
          display={`${minHealthPercent}%`}
          min={0}
          max={Math.round(limits.maxMinHealthPercent)}
          step={1}
          onChange={(value) => update("minHealthPercent", value / 100)}
        />

        <div className="space-y-6 border-t border-border pt-6">
          <SwitchField
            label={t("settings.combat.autoRespawn")}
            hint={t("settings.combat.autoRespawnHint", {
              max: limits.respawnLoopMaxDeaths,
              seconds: limits.respawnLoopWindowSeconds,
            })}
            checked={draft.autoRespawn}
            onChange={(value) => update("autoRespawn", value)}
          />
          <Collapse open={draft.autoRespawn}>
            <SwitchField
              label={t("settings.combat.autoPortal")}
              hint={t("settings.combat.autoPortalHint")}
              checked={draft.autoPortal}
              onChange={(value) => update("autoPortal", value)}
            />
          </Collapse>
        </div>
      </div>
    </SettingsShell>
  )
}

export function AutoEatSettingsPage() {
  const { t } = useI18n()
  const { snapshot, draft, update } = useSettings()
  const { limits } = snapshot

  return (
    <SettingsShell title={t("settings.eat.title")} description={t("settings.eat.desc")}>
      <div className="space-y-6">
        <SwitchField
          label={t("settings.eat.auto")}
          hint={t("settings.eat.autoHint")}
          checked={draft.autoEat}
          onChange={(value) => update("autoEat", value)}
        />

        <Collapse open={draft.autoEat}>
          <SliderField
            label={t("settings.eat.threshold")}
            hint={t("settings.eat.thresholdHint")}
            value={draft.eatThreshold}
            display={`${draft.eatThreshold} / 20`}
            min={limits.minEatThreshold}
            max={limits.maxEatThreshold}
            step={1}
            onChange={(value) => update("eatThreshold", value)}
          />
        </Collapse>
      </div>
    </SettingsShell>
  )
}

export function AutoCleanSettingsPage() {
  const { t } = useI18n()
  const { snapshot, draft, update, toggleDropItem, addDropItems } = useSettings()
  const [input, setInput] = useState("")
  const [cleaning, setCleaning] = useState(false)
  const { player, cleanup, inWorld, paused } = snapshot
  const inventory = player?.inventory ?? []
  const whitelist = draft.dropMode === "whitelist"
  const listed = new Set(draft.dropItems)

  // 按物品种类汇总当前背包（同一种物品可能占多格）。
  const kinds = new Map<string, { id: string; name: string; count: number; damageable: boolean }>()
  for (const item of inventory) {
    const existing = kinds.get(item.id)
    if (existing) {
      existing.count += item.count
      existing.damageable = existing.damageable && item.damageable
    } else {
      kinds.set(item.id, { id: item.id, name: item.name, count: item.count, damageable: item.damageable })
    }
  }
  const nameOf = (id: string) => kinds.get(id)?.name ?? shortItemId(id)
  // 草稿规则下会不会被扔掉（与后端 DropRules.shouldDrop 一致：有耐久的物品永不丢弃）。
  const willDrop = (id: string, damageable: boolean) =>
    !damageable && (whitelist ? !listed.has(id) : listed.has(id))
  const dropKinds = [...kinds.values()].filter((kind) => willDrop(kind.id, kind.damageable))
  const usedSlots = 36 - (player?.freeSlots ?? 36)
  // “立即清理”按已保存的规则执行（快照里的 droppable 就是用已保存配置算的）
  const canCleanNow = inWorld && !paused && !cleanup.active && inventory.some((item) => item.droppable)

  const cleanNow = async () => {
    if (cleaning) return
    setCleaning(true)
    try {
      const result = await api.clean()
      toast.success(t("toast.cleaning"), { description: result.message })
    } catch (error) {
      toast.error(t("toast.cleanFailed"), { description: errorMessage(error) })
    } finally {
      setCleaning(false)
    }
  }

  const submitItem = (event: FormEvent) => {
    event.preventDefault()
    const raw = input.trim()
    if (!raw) return
    const id = normalizeItemId(raw)
    if (!id) {
      toast.error(t("toast.invalidItemId"), { description: raw })
      return
    }
    if (!listed.has(id)) toggleDropItem(id)
    setInput("")
  }

  return (
    <SettingsShell title={t("settings.clean.title")} description={t("settings.clean.desc")}>
      <div className="space-y-6">
        <div className="flex flex-wrap items-start justify-between gap-3 rounded-lg border border-border bg-background/60 p-3.5 transition-colors hover:border-foreground/15">
          <div className="min-w-0 flex-1 basis-56 space-y-1">
            <Label>{t("settings.clean.cleanNow")}</Label>
            <p className="m-0 text-xs leading-5 text-muted-foreground">{t("settings.clean.cleanNowHint")}</p>
            {cleanup.stacks > 0 && (
              <p className="m-0 text-xs tabular-nums text-muted-foreground">
                {t("settings.clean.lastPass", { stacks: cleanup.stacks, items: cleanup.items })}
              </p>
            )}
          </div>
          <Button
            type="button"
            variant="secondary"
            size="sm"
            onClick={cleanNow}
            loading={cleaning || cleanup.active}
            disabled={!canCleanNow}
            iconLeft={<Trash2 />}
            className="shrink-0"
            title={canCleanNow ? t("launch.cleanTooltipOk") : t("launch.cleanTooltipNone")}
          >
            {cleaning || cleanup.active ? t("settings.clean.cleaningButton") : t("settings.clean.cleanNowButton")}
          </Button>
        </div>

        <SwitchField
          label={t("settings.clean.auto")}
          hint={t("settings.clean.autoHint")}
          checked={draft.autoDrop}
          onChange={(value) => update("autoDrop", value)}
        />

        <DropModeControl value={draft.dropMode} onChange={(value) => update("dropMode", value)} />

        <div className="space-y-2">
          <div className="flex items-baseline justify-between gap-3">
            <Label>{whitelist ? t("settings.clean.keepList") : t("settings.clean.list")}</Label>
            <span className="text-xs tabular-nums text-muted-foreground">
              {t("settings.clean.listCount", { count: draft.dropItems.length })}
            </span>
          </div>
          {draft.dropItems.length === 0 ? (
            <p
              className={cn(
                "m-0 rounded-lg border border-dashed px-3 py-2.5 text-xs leading-5",
                whitelist ? "border-warning/40 bg-warning/10 text-warning" : "border-border text-muted-foreground",
              )}
            >
              {whitelist ? t("settings.clean.emptyWhitelist") : t("settings.clean.emptyBlacklist")}
            </p>
          ) : (
            <div className="flex flex-wrap gap-1.5">
              {draft.dropItems.map((id) => (
                <span
                  key={id}
                  className="inline-flex h-7 items-center gap-1 rounded-full border border-border bg-card pr-1 pl-2.5 text-xs font-medium shadow-xs"
                >
                  {nameOf(id)}
                  <button
                    type="button"
                    onClick={() => toggleDropItem(id)}
                    aria-label={t("settings.clean.remove", { name: nameOf(id) })}
                    className="inline-flex size-5 cursor-pointer items-center justify-center rounded-full text-muted-foreground transition-colors outline-none hover:bg-muted hover:text-foreground focus-visible:ring-2 focus-visible:ring-ring/35"
                  >
                    <X className="size-3" />
                  </button>
                </span>
              ))}
            </div>
          )}
          <form onSubmit={submitItem} className="flex flex-wrap items-center gap-2">
            <Input
              value={input}
              onChange={(event) => setInput(event.target.value)}
              placeholder={t("settings.clean.addPlaceholder")}
              aria-label={t("settings.clean.addPlaceholder")}
              className="max-w-xs flex-1 basis-48 font-mono text-xs"
              spellCheck={false}
              autoComplete="off"
            />
            <Button type="submit" variant="secondary" size="sm" iconLeft={<Plus />} disabled={!input.trim()}>
              {t("settings.clean.add")}
            </Button>
            {!whitelist && (
              <Button type="button" variant="ghost" size="sm" onClick={() => addDropItems(COMMON_JUNK_ITEMS)}>
                {t("settings.clean.addJunk")}
              </Button>
            )}
          </form>
          <p className="m-0 text-xs leading-5 text-muted-foreground">{t("settings.clean.protectedHint")}</p>
          <p className="m-0 text-xs leading-5 text-muted-foreground">{t("settings.clean.bridgingHint")}</p>
        </div>

        <div className="space-y-2 border-t border-border pt-4">
          <div className="flex flex-wrap items-baseline justify-between gap-x-3 gap-y-1">
            <Label>{t("settings.clean.inventory")}</Label>
            {inWorld && player && (
              <span className="text-xs tabular-nums text-muted-foreground">
                {t("settings.clean.inventorySummary", { used: usedSlots, droppable: dropKinds.length })}
              </span>
            )}
          </div>
          <p className="m-0 text-xs leading-5 text-muted-foreground">{t("settings.clean.inventoryHint")}</p>
          {!inWorld ? (
            <p className="m-0 rounded-lg border border-dashed border-border px-3 py-2.5 text-xs text-muted-foreground">
              {t("settings.clean.noWorld")}
            </p>
          ) : kinds.size === 0 ? (
            <p className="m-0 rounded-lg border border-dashed border-border px-3 py-2.5 text-xs text-muted-foreground">
              {t("settings.clean.emptyInventory")}
            </p>
          ) : (
            <div className="grid gap-2 sm:grid-cols-2">
              {[...kinds.values()].map((kind) => {
                const drop = willDrop(kind.id, kind.damageable)
                const isListed = listed.has(kind.id)
                return (
                  <button
                    key={kind.id}
                    type="button"
                    onClick={() => toggleDropItem(kind.id)}
                    aria-pressed={isListed}
                    className={cn(
                      "flex min-w-0 cursor-pointer items-center gap-2 rounded-lg border px-2.5 py-2 text-left text-sm transition-colors duration-150 ease-out outline-none focus-visible:ring-2 focus-visible:ring-ring/35",
                      isListed
                        ? "border-brand-teal/50 bg-accent"
                        : "border-transparent bg-muted/50 hover:bg-accent/70",
                      drop && !isListed && "border-destructive/35",
                    )}
                  >
                    <span className="min-w-0 flex-1">
                      <span className="block truncate text-[13px] font-medium">{kind.name}</span>
                      <span className="block truncate font-mono text-[11px] text-muted-foreground">{kind.id}</span>
                    </span>
                    <span className="shrink-0 text-xs tabular-nums text-muted-foreground">×{kind.count}</span>
                    {kind.damageable ? (
                      <Badge tone="neutral">{t("settings.clean.badge.protected")}</Badge>
                    ) : drop ? (
                      <Badge tone="danger">{t("settings.clean.badge.drop")}</Badge>
                    ) : (
                      <Badge tone="success">{t("settings.clean.badge.keep")}</Badge>
                    )}
                  </button>
                )
              })}
            </div>
          )}
        </div>
      </div>
    </SettingsShell>
  )
}

export function SystemSettingsPage() {
  const { t } = useI18n()
  const { snapshot, draft, update, reload, reloading } = useSettings()
  const { limits, version, port, configPath } = snapshot

  return (
    <SettingsShell title={t("settings.system.title")} description={t("settings.system.desc")}>
      <div className="space-y-6">
        <SliderField
          label={t("settings.system.scanBudget")}
          hint={t("settings.system.scanBudgetHint")}
          value={draft.scanTimeBudgetMs}
          display={t("settings.system.ms", { value: draft.scanTimeBudgetMs })}
          min={limits.minScanBudgetMs}
          max={limits.maxScanBudgetMs}
          step={1}
          onChange={(value) => update("scanTimeBudgetMs", value)}
        />

        <SwitchField
          label={t("settings.system.reconnect")}
          hint={t("settings.system.reconnectHint")}
          checked={draft.autoReconnect}
          onChange={(value) => update("autoReconnect", value)}
        />

        <div className="flex items-start justify-between gap-3 rounded-lg border border-border bg-background/60 p-3.5 transition-colors hover:border-foreground/15">
          <div className="space-y-1">
            <Label>{t("settings.system.reload")}</Label>
            <p className="m-0 text-xs leading-5 text-muted-foreground">
              {t("settings.system.reloadHint", { cmd: "/craftbot reload" })}
            </p>
          </div>
          <Button
            type="button"
            variant="secondary"
            size="sm"
            onClick={reload}
            loading={reloading}
            iconLeft={<RefreshCw />}
            className="shrink-0"
          >
            {reloading ? t("settings.system.reloading") : t("settings.system.reloadButton")}
          </Button>
        </div>

        <div className="divide-y divide-border overflow-hidden rounded-lg border border-border bg-background/60">
          <InfoRow index={0} label={t("settings.system.info.webui")} value={`http://127.0.0.1:${port}/`} />
          <InfoRow index={1} label={t("settings.system.info.version")} value={`v${version}`} />
          <InfoRow
            index={2}
            label={t("settings.system.info.scanRange")}
            value={t("settings.system.info.scanRangeValue")}
            mono={false}
          />
          <InfoRow index={3} label={t("settings.system.info.configFile")} value={configPath} />
        </div>
      </div>
    </SettingsShell>
  )
}
