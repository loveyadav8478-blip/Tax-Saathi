"""Stands in for Ollama with scripted answers for samples 01 and 02, so the screen can be driven in seconds.

The second item of sample 01 has a wrong quantity and an HSN code that is not printed, so it needs review.
Usage: fake_model.py PORT
"""
import sys
import json,http.server
H={"a_supplierName":"Sample Backwater Electricals","b_supplierGstin":"32BBBBB0000B1Z2","c_buyerGstin":"32AAAAA0000A1ZB","d_invoiceNumber":"SBE/26-27/0142","e_invoiceDate":"05/11/2026","f_placeOfSupply":"Kerala","g_taxableValue":"8,341.50","h_cgst":"750.74","i_sgst":"750.74","j_igst":"","k_cess":"","l_roundOff":"","m_total":"9,842.98"}
def L(d,h,q,r,t,g,c,s,i): return dict(zip(["a_description","b_hsn","c_quantity","d_rate","e_taxableValue","f_gstRate","g_cgst","h_sgst","i_igst"],[d,h,q,r,t,g,c,s,i]))
S1=[L("LED tube light, 20 W","9405","12","285.00","3,420.00","18","307.80","307.80",""),L("Copper wire, 1.5 sq mm, 90 m coil","7777","12","1,640.50","4,921.50","18","442.94","442.94","")]
H2={**H,"a_supplierName":"Example Deccan Supplies","b_supplierGstin":"29CCCCC0000C1ZG","d_invoiceNumber":"EDS-2026-00871","e_invoiceDate":"18-Nov-2026","f_placeOfSupply":"Kerala (32)","g_taxableValue":"1,19,397.50","h_cgst":"","i_sgst":"","j_igst":"20,916.90","l_roundOff":"-0.40","m_total":"1,40,314.00"}
S2=[L("Office chair, mesh back","9401","8","14,350.00","1,14,800.00","18","","","20,664.00"),L("Desk calendar 2027","4910","25","84.30","2,107.50","12","","","252.90"),L("Printed reference book","4901","6","415.00","2,490.00","0","","","0.00")]
class R(http.server.BaseHTTPRequestHandler):
    def log_message(*a): pass
    def do_GET(s): s.out({"models":[{"name":"phi4-mini:latest","model":"phi4-mini:latest"}]})
    def out(s,b):
        b=json.dumps(b).encode(); s.send_response(200); s.send_header("Content-Type","application/json"); s.send_header("Content-Length",str(len(b))); s.end_headers(); s.wfile.write(b)
    protocol_version="HTTP/1.1"
    def body(s):
        if s.headers["Content-Length"]: return s.rfile.read(int(s.headers["Content-Length"]))
        d=b""
        while True:
            n=int(s.rfile.readline(),16); d+=s.rfile.read(n); s.rfile.readline()
            if n==0: return d
    def do_POST(s):
        q=json.loads(s.body()); two="EDS-2026" in q["messages"][0]["content"]
        a={"a_lines":S2 if two else S1} if "a_lines" in q["format"]["properties"] else (H2 if two else H)
        s.out({"model":"x","created_at":"2026-12-18T00:00:00Z","done":True,"done_reason":"stop","message":{"role":"assistant","content":json.dumps(a)}})
http.server.ThreadingHTTPServer(("127.0.0.1",int(sys.argv[1])),R).serve_forever()
