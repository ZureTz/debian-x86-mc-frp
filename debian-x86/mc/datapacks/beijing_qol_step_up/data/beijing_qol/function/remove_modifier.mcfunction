execute store success score @s stepup_state run attribute @s minecraft:step_height modifier value get beijing_qol:step_up 1
execute if score @s stepup_state matches 1 run attribute @s minecraft:step_height modifier remove beijing_qol:step_up
tag @s remove step_up_applied
