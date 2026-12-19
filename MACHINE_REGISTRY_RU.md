# Machine Registry — Warium 1.3.12

Все ID ниже проверены по `CrustyChunksModEntities` из предоставленного Warium JAR.
Namespace всех сущностей: `crusty_chunks`.

| Игровое имя | Registry ID | Игровая роль по описанию пользователя |
|---|---|---|
| Breacher | `breacher` | Камикадзе / прорыв |
| Striker | `striker` | Лёгкий двуногий стрелок |
| Hunter | `hunter` | Воздушная ракетно-пулемётная угроза |
| Rifler | `rifler` | Пехотный стрелок |
| Mortarer | `mortarer` | Артиллерия |
| Commander | `commander` | Наземная разведка / координация |
| CIWS | `ciws` | Зенитная установка |
| Assassin | `assassin` | Снайперская единица |
| Scout | `scout` | Воздушный разведчик / маркировка |
| Worker | `worker` | Четвероногая рядовая машина |
| Reaper | `reaper` | Истребитель |
| Eradicator | `eradicator_hull` | Тяжёлая четвероногая машина |
| Decimator | `decimator_hull` | Сверхтяжёлая шагающая машина |

Дополнительные части составных машин, также зарегистрированные Warium:

- `raidscout`
- `eradicator_turret`
- `eradicator_tank_turret`
- `decimator_ifv_turret`
- `decimator_flamer_turret`
- `decimator_support_turret`

`Eradicator` и `Decimator` состоят из нескольких сущностей-компонентов. Основные корпуса — `eradicator_hull` и `decimator_hull`. Не следует считать каждую турель отдельной полноценной машиной при расчёте популяции.

Патрульные кандидаты 0.3.0: `commander`, `raidscout`, `worker`, `rifler`, `striker`.
Воздушный `scout`, `hunter` и `reaper` не включены в наземный PatrolGoal.

## Дополнение 0.5.0

* Принадлежность к Warium определяется по тегу `crusty_chunks:robot` (в нём есть `prototype_hull`, которого нет в таблице выше) либо по неймспейсу `crusty_chunks`.
* Прячутся от трипода (наземные): commander, raidscout, worker, rifler, striker, assassin, mortarer, breacher. Патрулируют: commander, raidscout, worker, rifler, striker.
* Не прячутся: scout, hunter, reaper (воздух), ciws, все турели и корпуса eradicator/decimator/prototype.

## Дополнение 0.6.0 (классы `core/UnitClass`)

* GROUND_PATROL: commander, raidscout, worker, rifler, striker (колонна). GROUND_OTHER: assassin, breacher (только прячутся от трипода).
* ARTILLERY: mortarer. STATIC_AA: ciws. AIR_RECON: scout. AIR_STRIKE: hunter, reaper.
* HEAVY: eradicator_hull, decimator_hull, prototype_hull. TURRET (без логики): eradicator_turret, eradicator_tank_turret, decimator_ifv_turret, decimator_flamer_turret, decimator_support_turret.
* Разведчики (шлют PING): raidscout, commander, scout.

## Дополнение 0.6.4
* `scout` и `reaper`: скриптованные рейдовые мобы Warium. Класс OTHER: мод их не спавнит и не управляет ими. Воздух: только `hunter` (AIR_STRIKE).
* Разведчики пингов: `raidscout`, `commander`.

## Дополнение 0.6.8 (по jar Warium 1.3.12)
* `raidscout` и `reaper`: рейдовые/скриптованные мобы, класс OTHER, мод их не трогает. `scout`: воздушный дрон (AIR_RECON). Спотеры пингов: commander, scout.
* Параметры из Warium: ступенька (step height) commander 1.5, rifler 1.0, breacher 1.2, striker/worker/assassin/scout 0.6, eradicator 5.0, decimator 2.0, prototype 1.5, hunter 2.0; follow range: rifler 256, striker 128, commander/worker/breacher/assassin/hulls 64, scout/raidscout 16, hunter 256, prototype 128.
* Собственные цели движения Warium: commander RandomStroll 2, Panic 6; rifler/striker/assassin Avoid друг от друга 20 (приоритеты 6-8), stroll 12-13; worker/breacher stroll 9; eradicator/decimator stroll 5; prototype stroll 6, Melee 2. Только FloatGoal у mortarer и ciws.
