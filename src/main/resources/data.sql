INSERT IGNORE INTO menu_items(id,name,description,price,active) VALUES
(1,'Veg Burger','Classic burger with vegetable patty',80.00,TRUE),
(2,'Paneer Roll','Paneer tikka roll',110.00,TRUE),
(3,'Masala Tea','Indian spiced tea',25.00,TRUE);
INSERT IGNORE INTO ingredients(id,name,unit,stock,threshold_qty,unit_cost) VALUES
(1,'Burger Bun','piece',30,8,8),
(2,'Veg Patty','piece',25,6,25),
(3,'Paneer','gram',2000,500,0.35),
(4,'Roti','piece',30,8,5),
(5,'Tea Powder','gram',1000,200,0.45),
(6,'Milk','ml',5000,1000,0.07),
(7,'Spices','gram',500,100,0.20);
INSERT IGNORE INTO recipes(id,menu_item_id,ingredient_id,quantity_required) VALUES
(1,1,1,1),(2,1,2,1),
(3,2,3,100),(4,2,4,1),(5,2,7,5),
(6,3,5,10),(7,3,6,100),(8,3,7,2);
