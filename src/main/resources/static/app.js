const $ = (id) => document.getElementById(id);
const money = (v) => "₹" + Number(v || 0).toLocaleString("en-IN",{minimumFractionDigits:2,maximumFractionDigits:2});
const dateText = (v) => v ? new Date(v).toLocaleString("en-IN",{dateStyle:"medium",timeStyle:"short"}) : "—";
let menuItems = [], ingredients = [], selected = {};

async function api(url, options={}) {
  const response = await fetch("/api"+url, {headers:{"Content-Type":"application/json"}, ...options});
  const data = await response.json().catch(()=>({}));
  if (!response.ok) throw new Error(data.error || "Request failed. Please try again.");
  return data;
}
function toast(message, type="success") {
  const el=$("toast"); el.textContent=message; el.className="toast show "+type;
  setTimeout(()=>el.className="toast",4500);
}
function showPage(name) {
  document.querySelectorAll(".page").forEach(p=>p.classList.toggle("active",p.id==="page-"+name));
  document.querySelectorAll(".nav").forEach(b=>b.classList.toggle("active",b.dataset.page===name));
  const titles={dashboard:"Dashboard",orders:"Orders & Billing",menu:"Menu Management",inventory:"Inventory",purchases:"Purchase Orders & Invoices",reports:"Sales & Reports"};
  $("pageTitle").textContent=titles[name];
  if(name==="dashboard") loadDashboard();
  if(name==="orders"){loadMenu();loadOrders();}
  if(name==="menu"){loadMenu();loadInventory();}
  if(name==="inventory") loadInventory();
  if(name==="purchases"){loadPurchases();loadInvoices();}
  if(name==="reports") runReport();
}
document.querySelectorAll(".nav").forEach(b=>b.addEventListener("click",()=>showPage(b.dataset.page)));
document.querySelectorAll("[data-page]").forEach(b=>{if(!b.classList.contains("nav")) b.addEventListener("click",()=>showPage(b.dataset.page));});

async function loadDashboard(){
 try{
  const d=await api("/dashboard");
  $("dashSales").textContent=money(d.todaySales);$("dashOrders").textContent=d.todayOrders;
  $("dashLow").textContent=d.lowStockItems;$("dashExpenses").textContent=money(d.todayExpenses);
  const [stock,orders]=await Promise.all([api("/ingredients"),api("/orders")]);
  const low=stock.filter(x=>x.lowStock);
  $("lowStockList").innerHTML=low.length?low.map(x=>`<div class="bill-line"><span>${esc(x.name)} <small>(${fmt(x.stock)} ${esc(x.unit)} left)</small></span><span class="pill low">Low stock</span></div>`).join(""):'<div class="empty">All ingredients are above their reorder threshold.</div>';
  $("recentOrders").innerHTML=orders.slice(0,5).map(orderRow).join("")||emptyRow(5,"No orders have been placed yet.");
 }catch(e){toast(e.message,"error")}
}
function orderRow(o){return `<tr><td>#${o.id}</td><td>${esc(o.customerName)}</td><td>${dateText(o.createdAt)}</td><td><b>${money(o.total)}</b></td><td><span class="pill">${esc(o.status)}</span></td></tr>`}
function emptyRow(n,msg){return `<tr><td colspan="${n}" style="text-align:center;color:#a0a5b0;padding:25px">${msg}</td></tr>`}
function fmt(n){return Number(n||0).toLocaleString("en-IN",{maximumFractionDigits:3})}
function esc(s){return String(s??"").replace(/[&<>"']/g,c=>({"&":"&amp;","<":"&lt;",">":"&gt;",'"':"&quot;","'":"&#39;"}[c]))}

async function loadMenu(){
 try{
  menuItems=await api("/menu");
  $("menuTable").innerHTML=menuItems.map(m=>`<tr><td><b>${esc(m.name)}</b></td><td>${esc(m.description||"—")}</td><td>${money(m.price)}</td><td><span class="pill">${m.active?"Available":"Inactive"}</span></td></tr>`).join("")||emptyRow(4,"No menu items.");
  $("orderMenu").innerHTML=menuItems.filter(m=>m.active).map(m=>`<div class="pick-row"><div><b>${esc(m.name)}</b><small>${money(m.price)}</small></div><div class="pick-controls"><label style="margin:0">Qty</label><input type="number" min="0" step="1" value="${selected[m.id]||0}" data-qty="${m.id}"></div></div>`).join("");
  document.querySelectorAll("[data-qty]").forEach(i=>i.addEventListener("input",()=>{selected[i.dataset.qty]=Math.max(0,parseInt(i.value||0));updateOrderTotal()}));
  $("recipeMenu").innerHTML=menuItems.map(m=>`<option value="${m.id}">${esc(m.name)}</option>`).join("");
  updateOrderTotal();
 }catch(e){toast(e.message,"error")}
}
function updateOrderTotal(){let total=0;menuItems.forEach(m=>total+=m.price*(selected[m.id]||0));$("orderTotal").textContent=money(total)}
$("menuForm").addEventListener("submit",async e=>{
 e.preventDefault();const f=Object.fromEntries(new FormData(e.target));
 try{await api("/menu",{method:"POST",body:JSON.stringify(f)});e.target.reset();toast("Menu item added.");loadMenu()}catch(err){toast(err.message,"error")}
});
async function loadInventory(){
 try{
  ingredients=await api("/ingredients");
  $("inventoryTable").innerHTML=ingredients.map(i=>`<tr><td><b>${esc(i.name)}</b></td><td>${fmt(i.stock)}</td><td>${esc(i.unit)}</td><td>${fmt(i.thresholdQty)}</td><td>${money(i.unitCost)}</td><td><span class="pill ${i.lowStock?"low":""}">${i.lowStock?"Reorder required":"In stock"}</span></td></tr>`).join("")||emptyRow(6,"No ingredients added.");
  $("recipeIngredient").innerHTML=ingredients.map(i=>`<option value="${i.id}">${esc(i.name)} (${esc(i.unit)})</option>`).join("");
 }catch(e){toast(e.message,"error")}
}
$("ingredientForm").addEventListener("submit",async e=>{
 e.preventDefault();const f=Object.fromEntries(new FormData(e.target));
 try{await api("/ingredients",{method:"POST",body:JSON.stringify(f)});e.target.reset();toast("Ingredient added.");loadInventory()}catch(err){toast(err.message,"error")}
});
$("recipeForm").addEventListener("submit",async e=>{
 e.preventDefault();const f=Object.fromEntries(new FormData(e.target));
 try{await api("/recipes",{method:"POST",body:JSON.stringify(f)});toast("Recipe saved. This recipe will be used for automatic stock deduction.")}catch(err){toast(err.message,"error")}
});
$("placeOrder").addEventListener("click",async()=>{
 const customerName=$("customerName").value.trim();
 const items=Object.entries(selected).filter(([id,q])=>q>0).map(([menuItemId,quantity])=>({menuItemId:Number(menuItemId),quantity}));
 if(!customerName){toast("Enter the customer name.","error");return}
 if(!items.length){toast("Select at least one menu item.","error");return}
 try{
  const result=await api("/orders",{method:"POST",body:JSON.stringify({customerName,items})});
  const bill=await api("/orders/"+result.orderId);
  $("latestBill").innerHTML=`<div class="bill"><h4>RESTAURANT BILL</h4><div class="muted">Restaurant Automation System</div><div class="bill-line"><span>Bill / Order #${bill.id}</span><span>${dateText(bill.createdAt)}</span></div><div class="bill-line"><span>Customer</span><b>${esc(bill.customerName)}</b></div>${bill.items.map(i=>`<div class="bill-line"><span>${esc(i.itemName)} × ${i.quantity}</span><b>${money(i.lineTotal)}</b></div>`).join("")}<div class="bill-total"><span>TOTAL</span><span>${money(bill.total)}</span></div><div class="muted" style="margin-top:15px">Thank you! Visit again.</div></div>`;
  selected={};$("customerName").value="";await loadMenu();await loadInventory();await loadOrders();toast("Order #"+result.orderId+" placed. Bill generated and stock updated.");
 }catch(err){toast(err.message,"error")}
});
async function loadOrders(){
 try{const o=await api("/orders");$("ordersTable").innerHTML=o.map(orderRow).join("")||emptyRow(5,"No orders have been placed yet.");$("recentOrders").innerHTML=o.slice(0,5).map(orderRow).join("")||emptyRow(5,"No recent orders.")}catch(e){toast(e.message,"error")}
}
async function loadPurchases(){
 try{
  const p=await api("/purchase-orders");
  $("purchaseTable").innerHTML=p.map(x=>`<tr><td>#PO-${x.id}</td><td><b>${esc(x.ingredientName)}</b></td><td>${fmt(x.quantity)}</td><td>${esc(x.unit)}</td><td>${dateText(x.createdAt)}</td><td><span class="pill ${x.status==="PENDING"?"low":""}">${esc(x.status)}</span></td></tr>`).join("")||emptyRow(6,"No purchase orders. Low-stock items generate purchase orders automatically.");
  const pending=p.filter(x=>x.status==="PENDING");
  $("invoicePO").innerHTML=pending.map(x=>`<option value="${x.id}">PO-${x.id} · ${esc(x.ingredientName)} (${fmt(x.quantity)} ${esc(x.unit)})</option>`).join("");
  if(!pending.length)$("invoicePO").innerHTML='<option value="">No pending purchase orders</option>';
 }catch(e){toast(e.message,"error")}
}
async function loadInvoices(){
 try{
  const [list,cash,payments]=await Promise.all([api("/invoices"),api("/cash-account"),api("/supplier-payments")]);
  $("invoiceTable").innerHTML=list.map(x=>`<tr><td>#${x.id}</td><td>${esc(x.invoiceNumber)}</td><td>${esc(x.ingredientName)}</td><td>${fmt(x.receivedQuantity)}</td><td>${money(x.unitPrice)}</td><td><b>${money(x.amount)}</b></td><td>${dateText(x.createdAt)}</td></tr>`).join("")||emptyRow(7,"No invoices recorded yet.");
  $("cashBalance").textContent="Available cash: "+money(cash.balance);
  $("paymentInvoice").innerHTML=list.map(x=>`<option value="${x.id}">${esc(x.invoiceNumber)} · ${money(x.amount)}</option>`).join("")||'<option value="">No supplier invoices</option>';
  $("paymentsTable").innerHTML=payments.map(x=>`<tr><td>${esc(x.chequeNumber)}</td><td>${esc(x.invoiceNumber)}</td><td>${money(x.amount)}</td><td><span class="pill">${esc(x.status)}</span></td><td>${dateText(x.createdAt)}</td></tr>`).join("")||emptyRow(5,"No cheques issued yet.");
 }catch(e){toast(e.message,"error")}
}
$("invoiceForm").addEventListener("submit",async e=>{
 e.preventDefault();const f=Object.fromEntries(new FormData(e.target));
 try{const r=await api("/invoices",{method:"POST",body:JSON.stringify(f)});e.target.reset();toast(r.message+" Invoice amount: "+money(r.invoiceAmount));loadPurchases();loadInvoices();loadInventory()}catch(err){toast(err.message,"error")}
});
$("supplierPaymentForm").addEventListener("submit",async e=>{
 e.preventDefault();const f=Object.fromEntries(new FormData(e.target));
 try{const r=await api("/supplier-payments",{method:"POST",body:JSON.stringify(f)});e.target.reset();toast(r.message+" "+r.chequeNumber+" for "+money(r.amount)+". Remaining cash: "+money(r.remainingCash));loadInvoices()}catch(err){toast(err.message,"error")}
});
$("expenseForm").addEventListener("submit",async e=>{
 e.preventDefault();const f=Object.fromEntries(new FormData(e.target));
 try{await api("/expenses",{method:"POST",body:JSON.stringify(f)});e.target.reset();toast("Expense recorded.");runReport()}catch(err){toast(err.message,"error")}
});
async function runReport(){
 const month=$("reportMonth").value;
 try{const r=await api("/reports"+(month?"?month="+month:""));$("repSales").textContent=money(r.sales);$("repExpenses").textContent=money(r.expenses);$("repOrders").textContent=r.orders;$("repNet").textContent=money(r.net)}catch(e){toast(e.message,"error")}
}
$("runReport").addEventListener("click",runReport);
$("today").textContent=new Date().toLocaleDateString("en-IN",{day:"2-digit",month:"short",year:"numeric"});
$("reportMonth").value=new Date().toISOString().slice(0,7);
(async()=>{try{await api("/health");loadDashboard();loadMenu();loadInventory()}catch(e){toast("Backend or database connection is not ready. Follow the README setup steps.","error")}})();
