tag @s add step_up_enabled
tag @s add step_up_toggled
execute unless predicate beijing_qol:is_sneaking run function beijing_qol:apply_modifier
title @s actionbar [{text:"平滑上坡：",color:"gray"},{text:"已开启",color:"green",bold:true}]
