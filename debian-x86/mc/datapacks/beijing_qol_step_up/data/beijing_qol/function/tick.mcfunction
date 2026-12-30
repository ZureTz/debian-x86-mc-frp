# 1. Handle `/trigger stepup` toggle requests
execute as @a[scores={stepup=1..}] run function beijing_qol:toggle
execute as @a[scores={stepup=..-1}] run function beijing_qol:toggle

# 2. Initialize newly joined players once so `/trigger stepup` is immediately available
execute as @a unless score @s stepup matches -2147483648..2147483647 run function beijing_qol:init_player

# 3. Manage step_height modifier ONLY for players who opted in (zero work when nobody enabled it)
execute as @a[tag=step_up_enabled] run function beijing_qol:tick_player
